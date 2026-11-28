#!/usr/bin/env python3
"""The system under test for the mCSD ITI-130 simulator, in the standard library.

The Gazelle mCSD simulator (`mcsd-fhir-simulators`) has two families of sequences. The *Directory* ones
put the simulator in the mCSD Data Source role: it sends ITI-130 feed requests to a
system under test and grades the answers. So to see that half of the simulator work,
something has to play the mCSD Directory. This is that something.

Two roles in one process, both stubs:

  POST {base}/iua/token                     -> {"access_token": ...}
  POST {base}/fhir/{Type}                   -> 201 + Location            (ITI-130 create)
  PUT  {base}/fhir/{Type}/{id}              -> 200 + ETag + Last-Modified (ITI-130 update)
  DELETE {base}/fhir/{Type}/{id}            -> 204                        (ITI-130 delete)
  POST {base}/fhir                          -> 200 + transaction-response Bundle

The token endpoint is here because the simulator fetches an IUA access token before the
first request (`IuaClientImpl`, client_credentials against `mcsd.client.iua.endpoint`)
and by default that points at https://ehealthsuisse.ihe-europe.net. Nothing downstream
verifies the token, so a fixed opaque string is enough and the whole run stays local.

What the simulator actually checks (`StepVerifier`) is narrow and entirely about the
envelope, not the payload:

  create  201 + a Location header
  update  200 or 201 + ETag + Last-Modified
  delete  200, 202 or 204 (and a body if 200)
  every   a `traceparent` response header whose trace-id matches the request's

That last one is the interesting one -- W3C Trace Context is what CH EPR uses to
correlate a request across the actors -- and it is also the one an implementation is
most likely to forget. `--no-traceparent` drops it, so a run can be made to fail on
something real:

    ./mcsd-directory-sut.py                  # port 8649
    ./mcsd-directory-sut.py --no-traceparent # same, minus the trace context -> FAILED
    ./mcsd-directory-sut.py 9002

Resources are held in memory and never validated: this is a peer for the simulator to
talk to, not an mCSD Directory. See ../README.md.
"""

import json
import sys
import uuid
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

FHIR_PATH = "/fhir"
TOKEN_PATH = "/iua/token"
FHIR_JSON = "application/fhir+json"

# The simulator only ever addresses these three (McsdHttpClient.addResourceToUrl).
RESOURCE_TYPES = ("Practitioner", "PractitionerRole", "Organization")

# {"PractitionerRole": {"<id>": {"version": 2, "resource": {...}}}}
STORE = {t: {} for t in RESOURCE_TYPES}

echo_traceparent = True


def http_date():
    return datetime.now(timezone.utc).strftime("%a, %d %b %Y %H:%M:%S GMT")


def rejection(resource, url_id=None):
    """The three rules this stub enforces, or None if the resource is acceptable.

    Three of the seven Directory sequences are *error cases*: they send something
    deliberately wrong and expect to be turned away (400 or 422 on a create, 400 on
    an update, 400 / 202 / 500 on a transaction). A SUT that accepts everything fails
    those, and rightly so. These are the smallest rules that catch what the simulator's
    error fixtures actually get wrong -- each one is a real requirement, not a trick to
    make the runs green.
    """
    if not isinstance(resource, dict) or resource.get("resourceType") not in RESOURCE_TYPES:
        return 400, "Not an mCSD resource"
    # FHIR primitive: `active` is a boolean. The error-case transaction sends 0.
    if "active" in resource and not isinstance(resource["active"], bool):
        return 400, "Element 'active' must be a boolean"
    # FHIR update: the id in the body has to be the id being addressed. The error-case
    # update sends an unsubstituted placeholder.
    if url_id is not None and resource.get("id") not in (None, url_id):
        return 400, f"Resource id '{resource.get('id')}' does not match the id in the URL '{url_id}'"
    # CH.mCSD.PractitionerRole: practitioner 1..1, organization 1..1. The error-case
    # create leaves out the practitioner.
    if resource.get("resourceType") == "PractitionerRole":
        for element in ("practitioner", "organization"):
            if not resource.get(element):
                return 422, f"CH mCSD PractitionerRole requires '{element}'"
    return None


def operation_outcome(message):
    return {
        "resourceType": "OperationOutcome",
        "issue": [{"severity": "error", "code": "invalid", "diagnostics": message}],
    }


class Handler(BaseHTTPRequestHandler):
    server_version = "mcsd-directory-sut/1.0"

    # ---------------------------------------------------------------- plumbing

    def log_message(self, fmt, *args):
        sys.stderr.write("  %s\n" % (fmt % args))

    def body(self):
        length = int(self.headers.get("Content-Length") or 0)
        return self.rfile.read(length) if length else b""

    def respond(self, status, payload=None, headers=None):
        data = b"" if payload is None else json.dumps(payload).encode()
        self.send_response(status)
        # Echoing the request's traceparent is what ties the response back to the
        # request in the report; the simulator compares the trace-id of the two.
        traceparent = self.headers.get("traceparent")
        if echo_traceparent and traceparent:
            self.send_header("traceparent", traceparent)
        for name, value in (headers or {}).items():
            self.send_header(name, value)
        if data:
            self.send_header("Content-Type", FHIR_JSON)
            self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        if data:
            self.wfile.write(data)

    def base_url(self):
        host = self.headers.get("Host") or f"127.0.0.1:{self.server.server_port}"
        return f"http://{host}{FHIR_PATH}"

    def fhir_path(self):
        """The part of the path below the FHIR base, or None if this isn't a FHIR call."""
        path = self.path.split("?", 1)[0]
        if path == FHIR_PATH:
            return ""
        if path.startswith(FHIR_PATH + "/"):
            return path[len(FHIR_PATH) + 1:]
        return None

    # ------------------------------------------------------------------ store

    def store_resource(self, resource_type, resource, resource_id=None):
        entry = STORE[resource_type]
        resource_id = resource_id or str(uuid.uuid4())
        version = entry.get(resource_id, {}).get("version", 0) + 1
        entry[resource_id] = {"version": version, "resource": resource}
        return resource_id, version

    # --------------------------------------------------------------- requests

    def do_POST(self):
        if self.path.split("?", 1)[0].endswith(TOKEN_PATH):
            return self.token()

        path = self.fhir_path()
        if path is None:
            return self.respond(404, {"resourceType": "OperationOutcome"})
        if path == "":
            return self.transaction()
        if path in RESOURCE_TYPES:
            return self.create(path)
        return self.respond(404, {"resourceType": "OperationOutcome"})

    def do_PUT(self):
        parts = (self.fhir_path() or "").split("/")
        if len(parts) == 2 and parts[0] in RESOURCE_TYPES:
            return self.update(parts[0], parts[1])
        return self.respond(404, {"resourceType": "OperationOutcome"})

    def do_DELETE(self):
        parts = (self.fhir_path() or "").split("/")
        if len(parts) == 2 and parts[0] in RESOURCE_TYPES:
            return self.delete(parts[0], parts[1])
        return self.respond(404, {"resourceType": "OperationOutcome"})

    def do_GET(self):
        parts = (self.fhir_path() or "").split("/")
        if len(parts) == 2 and parts[0] in RESOURCE_TYPES:
            held = STORE[parts[0]].get(parts[1])
            if held:
                return self.respond(200, held["resource"])
        return self.respond(404, {"resourceType": "OperationOutcome"})

    # ----------------------------------------------------------------- actors

    def token(self):
        """The IUA Authorization Server, reduced to the one call the simulator makes."""
        self.body()
        self.respond(200, {
            "access_token": "mcsd-directory-sut-does-not-check-this",
            "token_type": "Bearer",
            "expires_in": 3600,
        })

    def create(self, resource_type):
        try:
            resource = json.loads(self.body() or b"{}")
        except ValueError:
            return self.respond(400, operation_outcome("Body is not JSON"))
        refused = rejection(resource)
        if refused:
            return self.respond(refused[0], operation_outcome(refused[1]))
        resource_id, version = self.store_resource(resource_type, resource)
        resource["id"] = resource_id
        # createOK() wants the Location header; the /_history/ suffix is what a real
        # FHIR server returns and the simulator parses the id back out of it.
        self.respond(201, resource, {
            "Location": f"{self.base_url()}/{resource_type}/{resource_id}/_history/{version}",
            "ETag": f'W/"{version}"',
            "Last-Modified": http_date(),
        })

    def update(self, resource_type, resource_id):
        try:
            resource = json.loads(self.body() or b"{}")
        except ValueError:
            return self.respond(400, operation_outcome("Body is not JSON"))
        refused = rejection(resource, url_id=resource_id)
        if refused:
            return self.respond(refused[0], operation_outcome(refused[1]))
        _, version = self.store_resource(resource_type, resource, resource_id)
        resource["id"] = resource_id
        # updateOK() checks ETag and Last-Modified, and nothing else.
        self.respond(200, resource, {
            "Location": f"{self.base_url()}/{resource_type}/{resource_id}/_history/{version}",
            "ETag": f'W/"{version}"',
            "Last-Modified": http_date(),
        })

    def delete(self, resource_type, resource_id):
        STORE[resource_type].pop(resource_id, None)
        self.respond(204)

    def transaction(self):
        """A transaction Bundle: answer entry by entry, in order.

        The simulator matches the entries of the response Bundle positionally against
        the step's configurations, and reads `status`, `location`, `etag` and
        `lastModified` out of each `entry.response` (JsonParser.parseJsonBody).
        """
        try:
            bundle = json.loads(self.body() or b"{}")
        except ValueError:
            return self.respond(400, operation_outcome("Body is not JSON"))

        # A transaction is all-or-nothing: one unacceptable entry and nothing is applied.
        for entry in bundle.get("entry", []):
            if entry.get("request", {}).get("method", "").upper() == "DELETE":
                continue
            url = entry.get("request", {}).get("url", "").lstrip("/")
            url_id = url.split("/")[1] if "/" in url else None
            refused = rejection(entry.get("resource", {}), url_id=url_id)
            if refused:
                return self.respond(400, operation_outcome(
                    f"Transaction rolled back, entry rejected: {refused[1]}"))

        entries = []
        for entry in bundle.get("entry", []):
            request = entry.get("request", {})
            method = request.get("method", "").upper()
            url = request.get("url", "").lstrip("/")
            resource_type = url.split("/")[0]
            resource_id = url.split("/")[1] if "/" in url else None
            if resource_type not in RESOURCE_TYPES:
                entries.append({"response": {"status": "404 Not Found"}})
                continue

            if method == "POST":
                new_id, version = self.store_resource(resource_type, entry.get("resource", {}))
                entries.append({"response": {
                    "status": "201 Created",
                    "location": f"{resource_type}/{new_id}/_history/{version}",
                    "etag": f'W/"{version}"',
                    "lastModified": http_date(),
                }})
            elif method == "PUT":
                _, version = self.store_resource(resource_type, entry.get("resource", {}), resource_id)
                entries.append({"response": {
                    "status": "200 OK",
                    "location": f"{resource_type}/{resource_id}/_history/{version}",
                    "etag": f'W/"{version}"',
                    "lastModified": http_date(),
                }})
            elif method == "DELETE":
                STORE[resource_type].pop(resource_id, None)
                entries.append({"response": {"status": "204 No Content"}})
            else:
                entries.append({"response": {"status": "405 Method Not Allowed"}})

        # transactionOK() wants HTTP 200 on the Bundle itself, then grades the entries.
        self.respond(200, {
            "resourceType": "Bundle",
            "id": str(uuid.uuid4()),
            "type": "transaction-response",
            "entry": entries,
        })


def main():
    global echo_traceparent
    args = sys.argv[1:]
    if "--no-traceparent" in args:
        echo_traceparent = False
        args.remove("--no-traceparent")
    port = int(args[0]) if args else 8649

    server = ThreadingHTTPServer(("127.0.0.1", port), Handler)
    print(f"mCSD Directory SUT on http://127.0.0.1:{port}{FHIR_PATH}")
    print(f"  IUA token endpoint  http://127.0.0.1:{port}{TOKEN_PATH}")
    if not echo_traceparent:
        print("  --no-traceparent: responses carry no trace context, runs will FAIL")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
