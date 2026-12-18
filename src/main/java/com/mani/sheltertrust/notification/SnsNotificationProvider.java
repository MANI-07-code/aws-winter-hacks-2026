package com.mani.sheltertrust.notification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.PublishRequest;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Component
@ConditionalOnProperty(name = "sheltertrust.notifications.provider", havingValue = "sns")
final class SnsNotificationProvider implements NotificationProvider {
    private static final Pattern UUID_TEXT = Pattern.compile("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
    private final SnsClient client;
    private final Map<UUID, String> topics;

    SnsNotificationProvider(SnsClient client,
                            @Value("${sheltertrust.notifications.sns-region}") String region,
                            @Value("${sheltertrust.notifications.sns-topic-mappings}") String mappings) {
        this.client = client;
        this.topics = parseTopics(SnsNotificationConfiguration.requireRegion(region).id(), mappings);
    }

    static Map<UUID, String> parseTopics(String region, String mappings) {
        if (mappings.isBlank()) {
            throw invalidTopics();
        }
        String partition = region.startsWith("cn-") ? "aws-cn" : region.startsWith("us-gov-") ? "aws-us-gov" : "aws";
        Pattern topic = Pattern.compile("arn:" + partition + ":sns:" + Pattern.quote(region)
                + ":[0-9]{12}:[A-Za-z0-9_-]{1,256}");
        Map<UUID, String> result = new HashMap<>();
        Set<String> uniqueTopics = new HashSet<>();
        for (String entry : mappings.split(",", -1)) {
            String[] parts = entry.split("=", -1);
            if (parts.length != 2 || !UUID_TEXT.matcher(parts[0].strip()).matches()
                    || !topic.matcher(parts[1].strip()).matches()) {
                throw invalidTopics();
            }
            UUID recipient = UUID.fromString(parts[0].strip());
            String arn = parts[1].strip();
            if (result.putIfAbsent(recipient, arn) != null || !uniqueTopics.add(arn)) {
                throw invalidTopics();
            }
        }
        return Map.copyOf(result);
    }

    @Override
    public Outcome send(NotificationMessage message) {
        String topic = topics.get(message.recipientId());
        if (topic == null) {
            return Outcome.UNMAPPED;
        }
        client.publish(PublishRequest.builder().topicArn(topic).subject(message.subject()).message(message.body()).build());
        return Outcome.PUBLISHED;
    }

    private static IllegalStateException invalidTopics() {
        return new IllegalStateException("SNS_TOPIC_MAPPINGS must assign each recipient UUID a unique Standard topic ARN in SNS_REGION");
    }
}
