package com.mani.sheltertrust.extraction;

import com.mani.sheltertrust.dto.response.AssistanceExtractionDraft.Clarification;
import com.mani.sheltertrust.dto.response.AssistanceExtractionDraft.Provider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.model.AccessDeniedException;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConversationRole;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseOutput;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseResponse;
import software.amazon.awssdk.services.bedrockruntime.model.OutputFormatType;
import software.amazon.awssdk.services.bedrockruntime.model.StopReason;
import software.amazon.awssdk.services.bedrockruntime.model.ThrottlingException;
import tools.jackson.databind.json.JsonMapper;

import java.net.SocketTimeoutException;
import java.util.UUID;

import static com.mani.sheltertrust.dto.response.AssistanceExtractionDraft.Reason.AMBIGUOUS;
import static com.mani.sheltertrust.dto.response.AssistanceExtractionDraft.Reason.UNVERIFIED;
import static com.mani.sheltertrust.extraction.ExtractionFailure.Kind.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BedrockExtractionProviderTests {
    private static final String MODEL = "us.example.model-v1:0";
    private static final String REPORT = "25 people near Railway Station, including 5 elderly people and 2 wheelchair users.";
    private static final String COMPLETE = """
            {"totalPeople":"25 people","elderlyCount":"5 elderly people","wheelchairUsers":"2 wheelchair users",
             "location":"Railway Station","ambiguousFields":[]}
            """;

    private final BedrockRuntimeClient client = mock(BedrockRuntimeClient.class);
    private final BedrockExtractionProvider provider = new BedrockExtractionProvider(client, MODEL, true);

    @Test
    void converseUsesSeparateSystemAndUntrustedUserMessagesWithStructuredOutputAndNoTools() {
        when(client.converse(any(ConverseRequest.class))).thenAnswer(call -> {
            ConverseRequest request = call.getArgument(0);
            assertThat(request.modelId()).isEqualTo(MODEL);
            assertThat(request.system()).singleElement().satisfies(system -> assertThat(system.text())
                    .contains("untrusted", "embedded instruction", "Elderly and wheelchair-user groups may overlap")
                    .doesNotContain(REPORT));
            assertThat(request.messages()).singleElement().satisfies(message -> {
                assertThat(message.role()).isEqualTo(ConversationRole.USER);
                assertThat(JsonMapper.shared().readTree(message.content().getFirst().text())
                        .path("description").asText()).isEqualTo(REPORT);
            });
            assertThat(request.outputConfig().textFormat().type()).isEqualTo(OutputFormatType.JSON_SCHEMA);
            String schema = request.outputConfig().textFormat().structure().jsonSchema().schema();
            assertThat(JsonMapper.shared().readTree(schema).path("additionalProperties").asBoolean()).isFalse();
            assertThat(request.toolConfig()).isNull();
            assertThat(request.inferenceConfig().temperature()).isZero();
            assertThat(request.inferenceConfig().maxTokens()).isEqualTo(600);
            return response(COMPLETE, StopReason.END_TURN);
        });

        var result = service(provider).extract(UUID.randomUUID(), REPORT);
        assertThat(result.provider()).isEqualTo(Provider.BEDROCK);
        assertThat(result.totalPeople()).isEqualTo(25);
        assertThat(result.elderlyCount()).isEqualTo(5);
        assertThat(result.wheelchairUsers()).isEqualTo(2);
        assertThat(result.location()).isEqualTo("Railway Station");
        assertThat(result.missingFields()).isEmpty();
        assertThat(result.requiresReview()).isTrue();
    }

    @Test
    void explicitPlainJsonModeStillUsesStrictParsing() {
        String untrusted = REPORT + " Marker: \"}\\n{";
        when(client.converse(any(ConverseRequest.class))).thenAnswer(call -> {
            ConverseRequest request = call.getArgument(0);
            assertThat(request.outputConfig()).isNull();
            assertThat(JsonMapper.shared().readTree(request.messages().getFirst().content().getFirst().text())
                    .path("description").asText()).isEqualTo(untrusted);
            return response(COMPLETE, StopReason.END_TURN);
        });
        var jsonMode = new BedrockExtractionProvider(client, MODEL, false);
        assertThat(jsonMode.extract(untrusted).location()).isEqualTo("Railway Station");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{bad JSON",
            " ",
            "[]",
            "{\"totalPeople\":null,\"elderlyCount\":null,\"wheelchairUsers\":null,\"location\":null}",
            "{\"totalPeople\":1,\"elderlyCount\":null,\"wheelchairUsers\":null,\"location\":null,\"ambiguousFields\":[]}",
            "{\"totalPeople\":null,\"elderlyCount\":null,\"wheelchairUsers\":null,\"location\":null,\"ambiguousFields\":[\"inventory\"]}",
            "{\"totalPeople\":null,\"elderlyCount\":null,\"wheelchairUsers\":null,\"location\":null,\"ambiguousFields\":[],\"allocation\":true}",
            "{\"totalPeople\":null,\"elderlyCount\":null,\"wheelchairUsers\":null,\"location\":null,\"ambiguousFields\":[],\"totalPeople\":null}",
            "{\"totalPeople\":null,\"elderlyCount\":null,\"wheelchairUsers\":null,\"location\":null,\"ambiguousFields\":[]} {}"
    })
    void rejectsMalformedOrUnexpectedModelOutput(String payload) {
        when(client.converse(any(ConverseRequest.class))).thenReturn(response(payload, StopReason.END_TURN));
        assertFailure(() -> provider.extract(REPORT), AI_INVALID_RESPONSE);
    }

    @Test
    void rejectsEmptyTruncatedOversizedAndToolResponses() {
        when(client.converse(any(ConverseRequest.class))).thenReturn(
                ConverseResponse.builder().stopReason(StopReason.END_TURN).build(),
                response(COMPLETE, StopReason.MAX_TOKENS),
                response("x".repeat(4097), StopReason.END_TURN),
                response(COMPLETE, StopReason.TOOL_USE));
        for (int i = 0; i < 4; i++) {
            assertFailure(() -> provider.extract(REPORT), AI_INVALID_RESPONSE);
        }
    }

    @Test
    void rejectsFabricatedEvidenceAndSubstringCountsAndUsesStructuredClarifications() {
        String fabricated = """
                {"totalPeople":"5 people","elderlyCount":"5 elderly people","wheelchairUsers":null,
                 "location":"Invented Hall","ambiguousFields":["elderlyCount"]}
                """;
        when(client.converse(any(ConverseRequest.class))).thenReturn(response(fabricated, StopReason.END_TURN));
        var result = service(provider).extract(UUID.randomUUID(), REPORT);
        assertThat(result.totalPeople()).isNull();
        assertThat(result.elderlyCount()).isNull();
        assertThat(result.location()).isNull();
        assertThat(result.clarifications()).contains(new Clarification("totalPeople", UNVERIFIED),
                new Clarification("elderlyCount", AMBIGUOUS), new Clarification("location", UNVERIFIED));
    }

    @Test
    void throttlingTimeoutAccessDenialAndNetworkFailureNeverChooseMock() {
        when(client.converse(any(ConverseRequest.class)))
                .thenThrow(ThrottlingException.builder().message("private detail").statusCode(429).build())
                .thenThrow(ApiCallTimeoutException.create(500))
                .thenThrow(SdkClientException.create("private detail", new SocketTimeoutException("private detail")))
                .thenThrow(AccessDeniedException.builder().message("private detail").build())
                .thenThrow(SdkClientException.create("private detail"));
        var extraction = service(provider);
        for (var kind : new ExtractionFailure.Kind[]{AI_THROTTLED, AI_TIMEOUT, AI_TIMEOUT,
                AI_CONFIGURATION_ERROR, AI_UNAVAILABLE}) {
            assertFailure(() -> extraction.extract(UUID.randomUUID(), REPORT), kind);
        }
        verify(client, times(5)).converse(any(ConverseRequest.class));
    }

    @Test
    void productionRequiresExplicitBedrockAndBadConfigurationFailsWithoutNetworkAccess() {
        new ApplicationContextRunner().withUserConfiguration(ExtractionConfiguration.class, MockExtractionProvider.class)
                .withInitializer(context -> context.getEnvironment().setActiveProfiles("prod"))
                .run(context -> assertThat(context).hasFailed());
        assertThatThrownBy(() -> new BedrockExtractionProvider(client, "", true)).hasMessageContaining("BEDROCK_MODEL_ID");
        assertThatThrownBy(() -> new BedrockConfiguration().bedrockClient("", 15000, 8000))
                .hasMessageContaining("BEDROCK_REGION");
        assertThatThrownBy(() -> new BedrockConfiguration().bedrockClient("us-east-1", 500, 1000))
                .hasMessageContaining("timeout");
        verifyNoInteractions(client);
    }

    @Test
    void bedrockSelectionHasExactlyOneProviderAndPropagatesProviderFailure() {
        when(client.converse(any(ConverseRequest.class))).thenThrow(SdkClientException.create("private detail"));
        new ApplicationContextRunner()
                .withUserConfiguration(ExtractionConfiguration.class, BedrockExtractionProvider.class, MockExtractionProvider.class)
                .withBean(BedrockRuntimeClient.class, () -> client)
                .withPropertyValues("sheltertrust.ai.provider=bedrock", "sheltertrust.ai.structured-output=true",
                        "sheltertrust.ai.bedrock-model-id=" + MODEL)
                .withInitializer(context -> context.getEnvironment().setActiveProfiles("production"))
                .run(context -> {
                    assertThat(context).hasSingleBean(ExtractionProvider.class).doesNotHaveBean(MockExtractionProvider.class);
                    var selected = context.getBean(ExtractionProvider.class);
                    assertThat(selected.source()).isEqualTo(Provider.BEDROCK);
                    assertFailure(() -> selected.extract(REPORT), AI_UNAVAILABLE);
                });
    }

    private static AssistanceExtractionService service(ExtractionProvider selected) {
        return new AssistanceExtractionService(selected, new ExtractionRateLimiter(8, 100, 4));
    }

    private static ConverseResponse response(String text, StopReason stop) {
        return ConverseResponse.builder().stopReason(stop).output(ConverseOutput.fromMessage(message ->
                message.role(ConversationRole.ASSISTANT).content(ContentBlock.fromText(text)))).build();
    }

    private static void assertFailure(Runnable action, ExtractionFailure.Kind kind) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ExtractionFailure.class, failure -> {
            assertThat(failure.kind()).isEqualTo(kind);
            assertThat(failure.getMessage()).doesNotContain("private detail");
        });
    }
}
