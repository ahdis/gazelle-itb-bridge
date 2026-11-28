package ch.ahdis.gazelle.itbbridge;

import ch.ahdis.gazelle.itbbridge.gazelle.SendInputs;
import com.gitb.model.core.AnyContent;
import com.gitb.model.core.ValueEmbeddingEnumeration;
import net.ihe.gazelle.simulation.business.setup.Parameter;
import net.ihe.gazelle.simulation.business.setup.ParameterType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Requirements "Typed simulation parameters", "Simulation timeout always sent" and the input handling. */
class SendInputsTest {

    private static AnyContent input(String name, String value, String type, ValueEmbeddingEnumeration embedding) {
        AnyContent content = new AnyContent();
        content.setName(name);
        content.setValue(value);
        content.setType(type);
        content.setEmbeddingMethod(embedding);
        return content;
    }

    private static AnyContent input(String name, String value) {
        return input(name, value, "string", ValueEmbeddingEnumeration.STRING);
    }

    @Test
    void aStringInputIsText() {
        assertEquals(ParameterType.TEXT, SendInputs.typeOf(input("a", "x")));
        assertEquals(ParameterType.TEXT, SendInputs.typeOf(input("a", "x", null, null)));
        assertEquals(ParameterType.TEXT, SendInputs.typeOf(input("a", "1", "number", ValueEmbeddingEnumeration.STRING)));
    }

    @Test
    void aBinaryInputIsAFileAndStaysBase64() {
        assertEquals(ParameterType.FILE, SendInputs.typeOf(input("a", "QUJD", null, ValueEmbeddingEnumeration.BASE_64)));
        assertEquals(ParameterType.FILE, SendInputs.typeOf(input("a", "QUJD", "binary", null)));
        Parameter parameter = SendInputs.of(List.of(input("f", "QUJD", "string", ValueEmbeddingEnumeration.BASE_64)))
                .parameters().get(0);
        assertEquals("QUJD", parameter.getValue());
        assertEquals(ParameterType.FILE, parameter.getType());
    }

    @Test
    void aBooleanInputIsBoolean() {
        Parameter parameter = SendInputs.of(List.of(input("self_test", "true", "boolean", ValueEmbeddingEnumeration.STRING)))
                .parameters().get(0);
        assertEquals("self_test", parameter.getName());
        assertEquals("true", parameter.getValue());
        assertEquals(ParameterType.BOOLEAN, parameter.getType());
    }

    @Test
    void controlInputsAreNotParameters() {
        SendInputs inputs = SendInputs.of(List.of(input("simulator", "http://sim/"), input("sequenceId", "seq"),
                input("timeoutSeconds", "300", "number", null), input("message", "Hello"),
                input("operation", "setup"), input("simulationId", "abc")));
        assertEquals("http://sim/", inputs.simulator());
        assertEquals("seq", inputs.sequenceId());
        assertEquals("300", inputs.timeoutSeconds());
        assertEquals("setup", inputs.operation());
        assertEquals("abc", inputs.simulationId());
        assertEquals(List.of("message"), inputs.parameters().stream().map(Parameter::getName).toList());
    }

    @Test
    void aMapInputContributesItsItemsInOrder() {
        AnyContent map = input("config", null, "map", null);
        map.getItem().add(input("a", "1"));
        map.getItem().add(input("sequenceId", "seq"));
        map.getItem().add(input("b", "true", "boolean", null));
        SendInputs inputs = SendInputs.of(List.of(input("first", "0"), map, input("last", "9")));
        assertEquals(List.of("first", "a", "b", "last"), inputs.parameters().stream().map(Parameter::getName).toList());
        assertEquals("seq", inputs.sequenceId());
        assertEquals(ParameterType.BOOLEAN, inputs.parameters().get(2).getType());
    }

    @Test
    void aParameterWithoutAValueIsSentEmpty() {
        assertEquals("", SendInputs.of(List.of(input("a", null))).parameters().get(0).getValue());
    }

    @Test
    void noInputsAtAll() {
        SendInputs inputs = SendInputs.of(null);
        assertNull(inputs.simulator());
        assertTrue(inputs.parameters().isEmpty());
    }

    @Test
    void theDefaultTimeout() {
        assertEquals(120, SendInputs.timeout(null, 120));
        assertEquals(120, SendInputs.timeout(" ", 120));
    }

    @Test
    void aTimeoutFromTheTestCase() {
        assertEquals(300, SendInputs.timeout("300", 120));
        assertEquals(300, SendInputs.timeout("300.0", 120));
        assertEquals(300, SendInputs.timeout("300.9", 120));
        assertEquals(1, SendInputs.timeout("1", 120));
    }

    @Test
    void aTimeoutThatIsNotAPositiveNumber() {
        for (String value : List.of("soon", "0", "-5", "0.5", "1e99", "NaN")) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> SendInputs.timeout(value, 120), value);
            assertTrue(e.getMessage().contains("timeoutSeconds"), e.getMessage());
        }
    }
}
