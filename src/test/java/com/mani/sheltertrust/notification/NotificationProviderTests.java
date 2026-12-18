package com.mani.sheltertrust.notification;

import com.mani.sheltertrust.enums.Role;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.PublishRequest;
import software.amazon.awssdk.services.sns.model.PublishResponse;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class NotificationProviderTests {
    private static final UUID MAPPED = UUID.randomUUID();
    // Synthetic topic strings only. The client is mocked and never contacts SNS.
    private static final String TOPIC = "arn:aws:sns:us-east-1:000000000000:fixture-topic";

    @Test
    void snsPublishesOnlyToTheMappedRecipientTopic() {
        SnsClient sns = mock(SnsClient.class);
        when(sns.publish(any(PublishRequest.class))).thenReturn(PublishResponse.builder().build());
        var provider = new SnsNotificationProvider(sns, "us-east-1", MAPPED + "=" + TOPIC);
        assertThat(provider.send(message(UUID.randomUUID()))).isEqualTo(NotificationProvider.Outcome.UNMAPPED);
        verifyNoInteractions(sns);

        var notice = message(MAPPED);
        assertThat(provider.send(notice)).isEqualTo(NotificationProvider.Outcome.PUBLISHED);
        verify(sns).publish(argThat((PublishRequest request) -> request.topicArn().equals(TOPIC)
                && request.subject().equals("ShelterTrust — Blanket transfer dispatched")
                && request.message().contains("7 blankets") && request.message().contains(notice.events().getFirst().reference().toString())
                && request.targetArn() == null && request.phoneNumber() == null));
        verifyNoMoreInteractions(sns);
    }

    @Test
    void snsRejectsMissingInvalidFifoWrongRegionAndSharedTopics() {
        SnsClient sns = mock(SnsClient.class);
        for (String map : List.of("", "invalid=" + TOPIC, MAPPED + "=" + TOPIC + ".fifo", MAPPED + "="
                + TOPIC.replace("us-east-1", "us-west-2"), MAPPED + "=" + TOPIC + "," + UUID.randomUUID() + "=" + TOPIC,
                MAPPED + "=" + TOPIC + "," + MAPPED + "=" + TOPIC + "-other")) {
            assertThatThrownBy(() -> new SnsNotificationProvider(sns, "us-east-1", map))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("SNS_TOPIC_MAPPINGS")
                    .hasMessageNotContaining(TOPIC);
        }
        assertThatThrownBy(() -> new SnsNotificationProvider(sns, "", MAPPED + "=" + TOPIC))
                .hasMessageContaining("SNS_REGION");
        verifyNoInteractions(sns);
    }

    @Test
    void mockIsTheOnlyDefaultProviderAndProductionRequiresExplicitSns() {
        var runner = new ApplicationContextRunner()
                .withUserConfiguration(NotificationConfiguration.class, MockNotificationProvider.class,
                        SnsNotificationProvider.class, SnsNotificationConfiguration.class);
        runner.run(context -> {
            assertThat(context).hasSingleBean(NotificationProvider.class).doesNotHaveBean(SnsClient.class);
            assertThat(context.getBean(NotificationProvider.class).send(message(MAPPED)))
                    .isEqualTo(NotificationProvider.Outcome.SIMULATED);
        });
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("prod"))
                .run(context -> assertThat(context).hasFailed());
    }

    private static NotificationMessage message(UUID recipient) {
        return new NotificationMessage(recipient, Role.COORDINATOR, List.of(new NotificationMessage.Item(
                NotificationEventType.RESOURCE_TRANSFER_DISPATCHED, UUID.randomUUID(), "Blanket transfer dispatched",
                "An approved transfer of 7 blankets has been dispatched.")));
    }
}
