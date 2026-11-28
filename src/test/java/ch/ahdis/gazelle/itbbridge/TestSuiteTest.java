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
    /** The one address in the suite: the default of the Directory under test, which is not ours to configure. */
    static final String DIRECTORY_DEFAULT = "http://127.0.0.1:8649/fhir";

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
        assertEquals(6, texts.size(), "the suite and five test cases: " + texts.keySet());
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
                "iuaHcpTokenPerson", "mcsdDirectory"), listed);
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
                assertTrue(found.startsWith("http://www.gitb.com/") || found.equals(DIRECTORY_DEFAULT),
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
    void thePersonsTestCaseKeepsItsThreeWaysToRun() {
        Document doc = testCases.get("iuaHcpTokenPerson");
        Map<String, Element> variables = new LinkedHashMap<>();
        elements(doc, "var").forEach(e -> variables.put(e.getAttribute("name"), e));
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
        List<String> order = new ArrayList<>();
        NodeList steps = elements(doc, "steps").get(0).getChildNodes();
        Element stop = null;
        for (int i = 0; i < steps.getLength(); i++) {
            if (steps.item(i) instanceof Element element) {
                order.add(element.getLocalName() + ":" + element.getAttribute("id"));
                if (element.getLocalName().equals("if")) {
                    stop = element;
                }
            }
        }
        assertNotNull(stop, "the if after the acknowledgement");
        assertTrue(order.indexOf("interact:acknowledge") < order.indexOf("if:")
                && order.indexOf("if:") < order.indexOf("send:resume"), order.toString());
        assertEquals("$delegateInteractions and not($acknowledge{completed} = 'true')",
                elements(stop, "cond").get(0).getTextContent().trim());
        List<Element> exits = elements(stop, "exit");
        assertEquals(1, exits.size());
        assertEquals("false", exits.get(0).getAttribute("success"));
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
