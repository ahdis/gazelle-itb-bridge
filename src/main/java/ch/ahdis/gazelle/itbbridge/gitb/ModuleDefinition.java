package ch.ahdis.gazelle.itbbridge.gitb;

import com.gitb.model.core.ConfigurationType;
import com.gitb.model.core.Metadata;
import com.gitb.model.core.TypedParameter;
import com.gitb.model.core.UsageEnumeration;
import com.gitb.model.ms.GetModuleDefinitionResponse;
import com.gitb.model.ms.MessagingModule;

import java.util.List;

/**
 * The static module definition. Every input is optional: ITB checks the inputs of every step against this list,
 * a receive step included, which has none of the inputs of a send.
 */
public final class ModuleDefinition {

    /** Kept from the Python adapter, so that nothing ITB recorded about the module changes. */
    public static final String ID = "GazelleSimulationAdapter";

    private ModuleDefinition() {
    }

    public static GetModuleDefinitionResponse of(String version) {
        Metadata metadata = new Metadata();
        metadata.setName(ID);
        metadata.setVersion(version);
        metadata.setDescription("gazelle-itb-bridge: drives a Gazelle Simulation Service API simulator from ITB.");

        MessagingModule module = new MessagingModule();
        module.setId(ID);
        module.setMetadata(metadata);
        module.setInputs(List.of(
                input("simulator", "string", "send: base URL of the Simulation Service (required there; optional "
                        + "for ITB, which checks every step, receive included, against this list)"),
                input("operation", "string", "setup (default) or resume"),
                input("sequenceId", "string", "setup: the sequence to run"),
                input("simulationId", "string", "resume: the id the setup returned"),
                input("timeoutSeconds", "number", "setup: seconds the simulator waits, 120 by default"),
                input("interaction", "string", "interact handler: an id for the interaction, e.g. acknowledge"),
                input("itbSession", "string", "interact handler: the ITB test session ($SESSION{sessionId}), "
                        + "to find the interaction by"),
                input("instruction", "string", "interact handler: what the person is asked to do")));
        module.setOutputs(List.of(output("httpStatus"), output("outcome"), output("simulationId"),
                output("instruction"), output("result"), output("report"), output("completed")));

        GetModuleDefinitionResponse response = new GetModuleDefinitionResponse();
        response.setModule(module);
        return response;
    }

    private static TypedParameter input(String name, String type, String description) {
        TypedParameter parameter = new TypedParameter();
        parameter.setName(name);
        parameter.setUse(UsageEnumeration.O);
        parameter.setKind(ConfigurationType.SIMPLE);
        parameter.setType(type);
        parameter.setDesc(description);
        return parameter;
    }

    private static TypedParameter output(String name) {
        TypedParameter parameter = new TypedParameter();
        parameter.setName(name);
        parameter.setType("string");
        return parameter;
    }
}
