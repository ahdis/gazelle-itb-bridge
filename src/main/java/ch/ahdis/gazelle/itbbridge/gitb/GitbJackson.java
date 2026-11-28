package ch.ahdis.gazelle.itbbridge.gitb;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gitb.model.core.ActorConfiguration;
import com.gitb.model.core.AnyContent;
import com.gitb.model.core.BasicRequest;
import com.gitb.model.core.Configuration;
import com.gitb.model.core.Metadata;
import com.gitb.model.core.Parameter;
import com.gitb.model.core.TestModule;
import com.gitb.model.ms.GetModuleDefinitionResponse;
import com.gitb.model.ms.InitiateResponse;
import com.gitb.model.ms.SendResponse;
import com.gitb.model.tr.ReportItem;
import com.gitb.model.tr.TestStepReportType;
import com.gitb.model.tr.ValidationCounters;
import com.gitb.model.tr.ValidationOverview;
import io.quarkus.jackson.ObjectMapperCustomizer;
import jakarta.inject.Singleton;

import java.util.List;

/**
 * The two adjustments the GITB model classes need to be written as ITB's REST JSON (design D1), as mix-ins on
 * {@code com.gitb.model} classes only: null properties are omitted, and so is an empty {@code item} list of an
 * {@link AnyContent}. An empty string {@code value} stays. Enums are written by name ({@code BASE_64}), which is
 * the mapper's default and the wire value.
 */
@Singleton
public class GitbJackson implements ObjectMapperCustomizer {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    abstract static class OmitNulls {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    abstract static class AnyContentMixIn {
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        abstract List<AnyContent> getItem();
    }

    /** Base classes cover their subclasses (SendRequest, TAR, MessagingModule, TypedParameter, …). */
    private static final List<Class<?>> OMIT_NULLS = List.of(
            BasicRequest.class, ActorConfiguration.class, Configuration.class, Metadata.class, Parameter.class,
            TestModule.class, GetModuleDefinitionResponse.class, InitiateResponse.class, SendResponse.class,
            TestStepReportType.class, ReportItem.class, ValidationCounters.class, ValidationOverview.class);

    @Override
    public void customize(ObjectMapper mapper) {
        configure(mapper);
    }

    public static ObjectMapper configure(ObjectMapper mapper) {
        OMIT_NULLS.forEach(type -> mapper.addMixIn(type, OmitNulls.class));
        mapper.addMixIn(AnyContent.class, AnyContentMixIn.class);
        return mapper;
    }
}
