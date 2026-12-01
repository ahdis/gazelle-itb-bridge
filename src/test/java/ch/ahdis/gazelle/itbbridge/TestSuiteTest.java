package ch.ahdis.gazelle.itbbridge;

import ch.ahdis.gazelle.itbbridge.gitb.ModuleDefinition;
import com.gitb.model.core.TypedParameter;
import com.gitb.model.ms.MessagingModule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The test suite gazelleSim in itb/testsuite/gazelle-sim, checked without ITB: against schema/gitb_tdl.xsd from
 * eu.europa.ec.itb:gitb-types-specs, and against the bridge's own module definition.
 */
class TestSuiteTest {

    static final Path SUITE = Path.of("itb", "testsuite", "gazelle-sim");
    static final String TDL = "http://www.gitb.com/tdl/v1/";
    static final String ADAPTER = "$DOMAIN{GazelleSimAdapter}";
    /** The inputs of a send step that the bridge reads itself; every other input is a simulation parameter. */
    static final Set<String> CONTROL_INPUTS =
            Set.of("simulator", "operation", "sequenceId", "simulationId", "timeoutSeconds");
    /**
     * The only addresses in the suite: defaults of a system under test, which are not ours to configure. Each is the
     * value of the reference system the acceptance net runs against; a vendor replaces it in the dialog.
     */
    static final Set<String> SYSTEM_UNDER_TEST_DEFAULTS = Set.of(
            "http://127.0.0.1:8649/fhir",                                                        // mcsdDirectory
            "http://127.0.0.1:8101/.well-known/oauth-authorization-server",                      // iuaAsHcpBasicToken
            "http://127.0.0.1:8104/fhir",                                                        // its resource
            "http://127.0.0.1:8105/fhir",                                                        // iuaRsAcceptsValidTokens
            "http://127.0.0.1:8091/realms/ch-openid-connect/.well-known/openid-configuration",   // oidcIdpCodeFlow
            "http://127.0.0.1:8092/callback");                                                   // its redirect URI
    /** The test cases of add-test-cases-more-simulators, each with its simulator's domain parameter. */
    static final Map<String, String> NEW_TEST_CASES = Map.of(
            "iuaAsHcpBasicToken", "$DOMAIN{IuaClientSimulator}",
            "iuaRsAcceptsValidTokens", "$DOMAIN{IuaRsChecker}",
            "oidcIdpCodeFlow", "$DOMAIN{OidcRpSimulator}",
            "oidcRpCodeFlowPerson", "$DOMAIN{OidcIdpSimulator}");
    static final Set<String> RUN_ALONE = Set.of("iuaAsHcpBasicToken", "iuaRsAcceptsValidTokens", "oidcIdpCodeFlow");

    static Schema schema;
    static Document suite;
    static final Map<String, Document> testCases = new LinkedHashMap<>();
    static final Map<String, String> texts = new LinkedHashMap<>();

    @BeforeAll
    static void load() throws Exception {
        URL xsd = TestSuiteTest.class.getResource("/schema/gitb_tdl.xsd");
        assertNotNull(xsd, "schema/gitb_tdl.xsd of gitb-types-specs is on the test classpath");
        // by URL, so that its import of gitb_core.xsd resolves next to it in the jar
        schema = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI).newSchema(xsd);
        suite = parse(SUITE.resolve("testSuite.xml"));
        try (Stream<Path> files = Files.list(SUITE.resolve("testCases"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".xml")).sorted().toList()) {
                testCases.put(file.getFileName().toString().replace(".xml", ""), parse(file));
            }
        }
    }

    static Document parse(Path file) throws Exception {
        texts.put(file.toString(), Files.readString(file));
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(file.toFile());
    }

    @Test
    void everyFileIsValidAgainstTheTdlSchema() throws IOException {
        assertEquals(10, texts.size(), "the suite and nine test cases: " + texts.keySet());
        for (String file : texts.keySet()) {
            try {
                schema.newValidator().validate(new StreamSource(Path.of(file).toFile()));
            } catch (SAXException e) {
                throw new AssertionError(file + " is not valid against schema/gitb_tdl.xsd: " + e.getMessage(), e);
            }
        }
        assertEquals("testsuite", suite.getDocumentElement().getLocalName());
        testCases.forEach((name, doc) -> assertEquals("testcase", doc.getDocumentElement().getLocalName(), name));
    }

    @Test
    void theSuiteListsExactlyTheTestCasesThatHaveAFile() {
        assertEquals("gazelleSim", suite.getDocumentElement().getAttribute("id"));
        Set<String> listed = new TreeSet<>();
        for (Element entry : elements(suite, "testcase")) {
            assertTrue(listed.add(entry.getAttribute("id")), "listed twice: " + entry.getAttribute("id"));
        }
        assertEquals(new TreeSet<>(testCases.keySet()), listed);
        assertEquals(Set.of("helloGazelle", "helloGazelleUnknownSequence", "iuaHcpTokenSelfTest",
                "iuaHcpTokenPerson", "mcsdDirectory", "iuaAsHcpBasicToken", "iuaRsAcceptsValidTokens",
                "oidcIdpCodeFlow", "oidcRpCodeFlowPerson"), listed);
        testCases.forEach((name, doc) ->
                assertEquals(name, doc.getDocumentElement().getAttribute("id"), "the id is the file name"));
    }

    @Test
    void everyHandlerIsTheAdapterParameterOverRest() {
        testCases.forEach((name, doc) -> {
            List<Element> transactions = elements(doc, "btxn");
            assertFalse(transactions.isEmpty(), name + " has a messaging transaction");
            List<Element> handled = new ArrayList<>(transactions);
            // an interact names a handler only when it can be delegated
            elements(doc, "interact").stream().filter(e -> e.hasAttribute("handler")).forEach(handled::add);
            for (Element element : handled) {
                String at = name + " " + element.getLocalName() + " " + element.getAttribute("id");
                assertEquals(ADAPTER, element.getAttribute("handler"), at);
                assertEquals("REST", element.getAttribute("handlerApiType"), at);
            }
            // messaging steps take their handler from the transaction, never their own
            for (String step : List.of("send", "receive")) {
                for (Element element : elements(doc, step)) {
                    assertFalse(element.hasAttribute("handler"), name + " " + step + " " + element.getAttribute("id"));
                    assertEquals("t1", element.getAttribute("txnId"), name + " " + element.getAttribute("id"));
                }
            }
        });
    }

    @Test
    void noFileHoldsAnAdapterOrSimulatorAddress() {
        Pattern url = Pattern.compile("https?://[^\\s\"'<>]+");
        texts.forEach((file, text) -> {
            assertFalse(text.contains("host.docker.internal"), file);
            Matcher matcher = url.matcher(text);
            while (matcher.find()) {
                String found = matcher.group();
                assertTrue(found.startsWith("http://www.gitb.com/") || SYSTEM_UNDER_TEST_DEFAULTS.contains(found),
                        file + " holds the address " + found);
            }
        });
        testCases.forEach((name, doc) -> {
            for (Element send : elements(doc, "send")) {
                List<String> simulators = inputs(send).entrySet().stream()
                        .filter(e -> e.getKey().equals("simulator")).map(Map.Entry::getValue).toList();
                assertEquals(1, simulators.size(), name + " " + send.getAttribute("id") + " names its simulator");
                assertTrue(simulators.get(0).matches("\\$DOMAIN\\{\\w+}"),
                        name + " " + send.getAttribute("id") + ": " + simulators.get(0));
            }
        });
    }

    @Test
    void theControlInputsAndTheOutputsReadAreTheBridges() {
        MessagingModule module = ModuleDefinition.of("test").getModule();
        Set<String> inputs = module.getInputs().stream().map(TypedParameter::getName).collect(Collectors.toSet());
        Set<String> outputs = module.getOutputs().stream().map(TypedParameter::getName).collect(Collectors.toSet());

        Set<String> usedControls = new TreeSet<>();
        Set<String> read = new TreeSet<>();
        testCases.forEach((name, doc) -> {
            Set<String> steps = new TreeSet<>();
            for (String kind : List.of("send", "receive")) {
                elements(doc, kind).forEach(e -> steps.add(e.getAttribute("id")));
            }
            for (Element send : elements(doc, "send")) {
                inputs(send).keySet().stream().filter(CONTROL_INPUTS::contains).forEach(usedControls::add);
            }
            for (Element interact : elements(doc, "interact")) {
                if (!interact.hasAttribute("handler")) {
                    continue;
                }
                steps.add(interact.getAttribute("id"));
                for (Element config : children(interact, "handlerConfig")) {
                    for (String input : inputs(config).keySet()) {
                        assertTrue(inputs.contains(input), name + ": handlerConfig input " + input);
                    }
                }
            }
            Matcher reference = Pattern.compile("\\$(\\w+)\\{(\\w+)}").matcher(texts.get(
                    SUITE.resolve("testCases").resolve(name + ".xml").toString()));
            while (reference.find()) {
                if (steps.contains(reference.group(1))) {
                    read.add(reference.group(2));
                }
            }
        });
        for (String control : usedControls) {
            assertTrue(inputs.contains(control), "send input " + control + " is in the module definition");
        }
        assertTrue(usedControls.containsAll(Set.of("simulator", "operation", "sequenceId", "simulationId")),
                "the suite exercises " + usedControls);
        assertEquals(Set.of("outcome", "simulationId", "instruction", "result", "completed"), read);
        for (String output : read) {
            assertTrue(outputs.contains(output), "output " + output + " is in the module definition");
        }
    }

    @Test
    void oneSimulatorParameterPerNewTestCase() {
        NEW_TEST_CASES.forEach((name, simulator) -> {
            Document doc = testCases.get(name);
            assertNotNull(doc, name);
            List<Element> sends = elements(doc, "send");
            assertEquals(List.of("setup", "resume"), sends.stream().map(e -> e.getAttribute("id")).toList(), name);
            for (Element send : sends) {
                assertEquals(simulator, inputs(send).get("simulator"), name + " " + send.getAttribute("id"));
            }
        });
        // no two test cases of the change share a simulator, and none uses a parameter of before
        assertEquals(4, Set.copyOf(NEW_TEST_CASES.values()).size());
    }

    @Test
    void eachNewSetupSendsItsSequenceAndExactlyItsParameters() {
        assertSetup("iuaAsHcpBasicToken", "'HCP Basic Token'", Map.of(
                "metadata_url", "$metadataUrl", "resource", "$resource", "self_test", "$selfTest"));
        assertSetup("iuaRsAcceptsValidTokens", "'Accepts Valid Tokens'", Map.of(
                "base_url", "$baseUrl", "issuer_name", "$issuerName", "fixture_loaded", "$fixtureLoaded",
                "key_wait_seconds", "$keyWaitSeconds"));
        assertSetup("oidcIdpCodeFlow", "'Authorization Code Flow'", Map.of(
                "discovery_url", "$discoveryUrl", "client_id", "$clientId", "redirect_uri", "$redirectUri",
                "username", "$username", "password", "$password", "gln", "$gln", "self_test", "$selfTest"));
        assertSetup("oidcRpCodeFlowPerson", "'Authorization Code Flow'", Map.of(
                "client_id", "$clientId", "redirect_uri", "$redirectUri", "client_jwks_uri", "$clientJwksUri"));
        // a typed boolean reaches the simulator as a BOOLEAN parameter
        for (String[] typed : new String[][] {{"iuaAsHcpBasicToken", "selfTest"},
                {"iuaRsAcceptsValidTokens", "fixtureLoaded"}, {"oidcIdpCodeFlow", "selfTest"}}) {
            assertEquals("boolean", variables(testCases.get(typed[0])).get(typed[1]).getAttribute("type"), typed[0]);
        }
        // the relying party's run may take the simulator's 302 s: the adapter waits 420 s; the others the default
        assertEquals("'420'", inputs(step(testCases.get("oidcRpCodeFlowPerson"), "send", "setup")).get("timeoutSeconds"));
        for (String name : RUN_ALONE) {
            assertFalse(inputs(step(testCases.get(name), "send", "setup")).containsKey("timeoutSeconds"), name);
        }
    }

    private static void assertSetup(String name, String sequence, Map<String, String> parameters) {
        Map<String, String> inputs = inputs(step(testCases.get(name), "send", "setup"));
        assertEquals(sequence, inputs.get("sequenceId"), name);
        Map<String, String> sent = new LinkedHashMap<>(inputs);
        sent.keySet().removeAll(CONTROL_INPUTS);
        assertEquals(new java.util.TreeMap<>(parameters), new java.util.TreeMap<>(sent), name + " sends");
    }

    @Test
    void eachNewTestCaseAsksForTheSystemUnderTestFirst() {
        NEW_TEST_CASES.keySet().forEach(name -> {
            Document doc = testCases.get(name);
            List<String> order = stepOrder(doc);
            assertEquals("interact:system", order.get(0), name + " begins with the dialog");
            Map<String, Element> variables = variables(doc);
            Set<String> asked = new TreeSet<>();
            for (Element request : children(step(doc, "interact", "system"), "request")) {
                String bound = request.getTextContent().trim();
                assertTrue(bound.matches("\\$\\w+"), name + ": a request is bound to a variable, not " + bound);
                assertNotNull(variables.get(bound.substring(1)), name + ": variable " + bound);
                assertTrue(asked.add(bound), name + " asks twice for " + bound);
            }
            // what the setup sends is what the dialog asked for, and the test case's fixed values
            Set<String> sent = new TreeSet<>(inputs(step(doc, "send", "setup")).values());
            sent.removeIf(value -> !value.matches("\\$\\w+"));
            Set<String> fixed = name.equals("iuaRsAcceptsValidTokens") ? Set.of("$keyWaitSeconds") : Set.of();
            Set<String> expected = new TreeSet<>(asked);
            expected.addAll(fixed);
            assertEquals(expected, sent, name);
        });
    }

    @Test
    void theTestCasesThatRunAloneResumeWithoutAPerson() {
        for (String name : RUN_ALONE) {
            assertEquals(List.of("interact:system", "btxn:", "send:setup", "log:", "send:resume", "receive:report",
                    "etxn:", "verify:"), stepOrder(testCases.get(name)), name);
            Element verify = elements(testCases.get(name), "verify").get(0);
            assertEquals("$report{result}", inputs(verify).get("actual"), name);
            assertEquals("'PASSED'", inputs(verify).get("expected"), name);
            assertEquals("$setup{instruction}", elements(testCases.get(name), "log").get(0).getTextContent().trim());
        }
    }

    @Test
    void noKeyAndOnlyTheTestUsersPasswordPassThroughTheSuite() {
        Pattern secret = Pattern.compile("(?i)password|secret|private|\\bkey\\b|_key|Key\\b");
        testCases.forEach((name, doc) -> {
            List<String> names = new ArrayList<>();
            elements(doc, "var").forEach(e -> names.add(e.getAttribute("name")));
            elements(doc, "input").forEach(e -> names.add(e.getAttribute("name")));
            for (Element request : elements(doc, "request")) {
                names.add(request.getAttribute("name"));
                names.add(request.getTextContent().trim());
            }
            for (String found : names) {
                if (name.equals("oidcIdpCodeFlow") && (found.equals("password") || found.equals("$password"))) {
                    continue;
                }
                // keyWaitSeconds is a number of seconds; clientJwks and clientJwksUri are public keys
                if (found.equals("keyWaitSeconds") || found.equals("$keyWaitSeconds") || found.equals("key_wait_seconds")) {
                    continue;
                }
                assertFalse(secret.matcher(found).find(), name + " names " + found);
            }
        });
        Document doc = testCases.get("oidcIdpCodeFlow");
        Element password = variables(doc).get("password");
        assertNotNull(password);
        assertTrue(elements(password, "value").isEmpty(), "the password has no default");
        List<Element> requests = children(step(doc, "interact", "system"), "request").stream()
                .filter(e -> e.getTextContent().trim().equals("$password")).toList();
        assertEquals(1, requests.size());
        assertEquals("SECRET", requests.get(0).getAttribute("inputType"));
        assertFalse(requests.get(0).hasAttribute("default"), "nothing prefills the password");
        assertEquals("false", requests.get(0).getAttribute("report"), "the password is not part of the step's report");
        // and no other request of the suite is a secret
        testCases.forEach((name, other) -> {
            for (Element request : elements(other, "request")) {
                if (request != requests.get(0)) {
                    assertFalse("SECRET".equals(request.getAttribute("inputType")), name);
                }
            }
        });
    }

    @Test
    void thePersonsTestCasesKeepTheirThreeWaysToRun() {
        for (String name : List.of("iuaHcpTokenPerson", "oidcRpCodeFlowPerson")) {
            assertThreeWaysToRun(name, testCases.get(name));
        }
    }

    private static void assertThreeWaysToRun(String name, Document doc) {
        Map<String, Element> variables = variables(doc);
        assertVariable(variables, "skipInteractions", "boolean", "false");
        assertVariable(variables, "delegateInteractions", "boolean", "false");
        assertVariable(variables, "acknowledgeTimeout", "number", "600000");

        Element acknowledge = elements(doc, "interact").stream()
                .filter(e -> e.getAttribute("id").equals("acknowledge")).findFirst().orElseThrow();
        assertEquals("$skipInteractions", acknowledge.getAttribute("skipped"));
        assertEquals("$delegateInteractions", acknowledge.getAttribute("handlerEnabled"));
        assertEquals("$acknowledgeTimeout", acknowledge.getAttribute("timeout"));
        Element completed = children(acknowledge, "request").stream()
                .filter(e -> e.getAttribute("name").equals("completed")).findFirst().orElseThrow();
        assertEquals("$delegateInteractions", completed.getAttribute("included"));

        // nobody acknowledged: exit with failure, before the resume
        List<String> order = stepOrder(doc);
        Element stop = children(elements(doc, "steps").get(0), "if").stream().findFirst().orElse(null);
        assertNotNull(stop, name + ": the if after the acknowledgement");
        assertTrue(order.indexOf("send:setup") < order.indexOf("interact:acknowledge")
                && order.indexOf("interact:acknowledge") < order.indexOf("if:")
                && order.indexOf("if:") < order.indexOf("send:resume"), name + " " + order);
        assertEquals("$delegateInteractions and not($acknowledge{completed} = 'true')",
                elements(stop, "cond").get(0).getTextContent().trim());
        List<Element> exits = elements(stop, "exit");
        assertEquals(1, exits.size());
        assertEquals("false", exits.get(0).getAttribute("success"));
    }

    /** The direct children of the steps element, as "<kind>:<id>". */
    private static List<String> stepOrder(Document doc) {
        List<String> order = new ArrayList<>();
        NodeList steps = elements(doc, "steps").get(0).getChildNodes();
        for (int i = 0; i < steps.getLength(); i++) {
            if (steps.item(i) instanceof Element element) {
                order.add(element.getLocalName() + ":" + element.getAttribute("id"));
            }
        }
        return order;
    }

    private static Map<String, Element> variables(Document doc) {
        Map<String, Element> variables = new LinkedHashMap<>();
        elements(doc, "var").forEach(e -> variables.put(e.getAttribute("name"), e));
        return variables;
    }

    private static Element step(Document doc, String kind, String id) {
        return elements(doc, kind).stream().filter(e -> e.getAttribute("id").equals(id)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + kind + " " + id));
    }

    private static void assertVariable(Map<String, Element> variables, String name, String type, String value) {
        Element variable = variables.get(name);
        assertNotNull(variable, "variable " + name);
        assertEquals(type, variable.getAttribute("type"), name);
        assertEquals(value, elements(variable, "value").get(0).getTextContent().trim(), name);
    }

    /** Descendants in the TDL namespace with this local name. */
    private static List<Element> elements(org.w3c.dom.Node from, String localName) {
        NodeList nodes = from instanceof Document doc
                ? doc.getElementsByTagNameNS(TDL, localName)
                : ((Element) from).getElementsByTagNameNS(TDL, localName);
        List<Element> found = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            found.add((Element) nodes.item(i));
        }
        return found;
    }

    private static List<Element> children(Element parent, String localName) {
        return elements(parent, localName).stream().filter(e -> e.getParentNode() == parent).toList();
    }

    /** The direct input children of a step, by name. */
    private static Map<String, String> inputs(Element step) {
        Map<String, String> inputs = new LinkedHashMap<>();
        for (Element input : children(step, "input")) {
            inputs.put(input.getAttribute("name"), input.getTextContent().trim());
        }
        return inputs;
    }
}
