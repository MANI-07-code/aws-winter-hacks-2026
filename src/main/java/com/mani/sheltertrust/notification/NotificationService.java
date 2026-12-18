package com.mani.sheltertrust.notification;

import com.mani.sheltertrust.entities.Allocation;
import com.mani.sheltertrust.entities.AllocationPlan;
import com.mani.sheltertrust.entities.ResourceTransfer;
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.notification.NotificationMessage.Item;
import com.mani.sheltertrust.repositories.AppUsersRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;

import static com.mani.sheltertrust.notification.NotificationEventType.*;

@Service
public class NotificationService {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationService.class);

    private final AppUsersRepository users;
    private final NotificationProvider provider;
    private final Executor executor;

    NotificationService(AppUsersRepository users, NotificationProvider provider,
                        @Qualifier("notificationExecutor") Executor executor) {
        this.users = users;
        this.provider = provider;
        this.executor = executor;
    }

    public void planGenerated(UUID planId, List<Allocation> allocations, List<ResourceTransfer> transfers) {
        Map<UUID, List<Item>> byCoordinator = new LinkedHashMap<>();
        Item generated = new Item(ALLOCATION_PLAN_GENERATED, planId, "Allocation plan ready for review",
                "Your shelter is involved in a new accommodation proposal. Please sign in to review the plan.");
        for (Allocation allocation : allocations) {
            coordinatorItems(byCoordinator, allocation.getShelter().getCoordinator().getId(), generated);
        }
        for (ResourceTransfer transfer : transfers) {
            String blankets = blankets(transfer.getBlankets());
            coordinatorItems(byCoordinator, transfer.getDonor().getCoordinator().getId(), generated).add(
                    new Item(RESOURCE_TRANSFER_PROPOSED, transfer.getId(), "Blanket transfer proposed",
                            "Your shelter is a proposed donor of " + blankets
                                    + ". Please sign in to review and confirm transportation availability."));
            coordinatorItems(byCoordinator, transfer.getRecipient().getCoordinator().getId(), generated).add(
                    new Item(RESOURCE_TRANSFER_PROPOSED, transfer.getId(), "Blanket transfer proposed",
                            "Your shelter may receive " + blankets + ". Please sign in to review and accept the incoming transfer."));
        }
        enqueueAfterCommit(byCoordinator.entrySet().stream()
                .map(entry -> new NotificationMessage(entry.getKey(), Role.COORDINATOR, entry.getValue())).toList());
    }

    public void planApproved(AllocationPlan plan, long people) {
        Item approved = new Item(ALLOCATION_PLAN_APPROVED, plan.getId(), "Allocation plan approved",
                "Coordinators approved the allocation plan for " + people
                        + " people. Please sign in to review accommodation commitments and any pending transfers.");
        List<Item> items = plan.getStatus() == PlanStatus.CONFIRMED
                ? List.of(approved, confirmation(plan.getId(), people)) : List.of(approved);
        enqueueAfterCommit(List.of(workerMessage(plan, items)));
    }

    public void transferDispatched(ResourceTransfer transfer) {
        Item dispatched = new Item(RESOURCE_TRANSFER_DISPATCHED, transfer.getId(), "Blanket transfer dispatched",
                "An approved transfer of " + blankets(transfer.getBlankets())
                        + " has been dispatched to your shelter. Please sign in and confirm delivery after receipt.");
        enqueueAfterCommit(List.of(coordinator(transfer.getRecipient().getCoordinator().getId(), dispatched)));
    }

    public void transferDelivered(ResourceTransfer transfer, long confirmedPeople) {
        Item delivered = new Item(RESOURCE_TRANSFER_DELIVERED, transfer.getId(), "Blanket transfer delivered",
                "The receiving shelter recorded delivery of " + blankets(transfer.getBlankets())
                        + ". Please sign in to review the updated transfer.");
        UUID donor = transfer.getDonor().getCoordinator().getId();
        UUID recipient = transfer.getRecipient().getCoordinator().getId();
        List<NotificationMessage> messages = new ArrayList<>();
        messages.add(coordinator(donor, delivered));
        if (!recipient.equals(donor)) {
            messages.add(coordinator(recipient, delivered));
        }
        if (confirmedPeople > 0) {
            var plan = transfer.getPlan();
            messages.add(workerMessage(plan, List.of(confirmation(plan.getId(), confirmedPeople))));
        }
        enqueueAfterCommit(messages);
    }

    private static Item confirmation(UUID planId, long people) {
        return new Item(ACCOMMODATION_CONFIRMED, planId, "Accommodation commitments confirmed",
                "Resource-backed accommodation commitments are confirmed for " + people
                        + " people. Please sign in to review the confirmed plan.");
    }

    private static List<Item> coordinatorItems(Map<UUID, List<Item>> byCoordinator, UUID user, Item generated) {
        return byCoordinator.computeIfAbsent(user, ignored -> new ArrayList<>(List.of(generated)));
    }

    private static NotificationMessage workerMessage(AllocationPlan plan, List<Item> items) {
        return new NotificationMessage(plan.getRequest().getWorker().getId(), Role.OUTREACH_WORKER, items);
    }

    private static NotificationMessage coordinator(UUID id, Item item) {
        return new NotificationMessage(id, Role.COORDINATOR, List.of(item));
    }

    private static String blankets(int count) {
        return count + (count == 1 ? " blanket" : " blankets");
    }

    private void enqueueAfterCommit(List<NotificationMessage> messages) {
        if (messages.isEmpty() || !TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        List<NotificationMessage> snapshot = List.copyOf(messages);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            private final Set<Object> laterSavepoints = new HashSet<>();
            private boolean rolledBack;

            @Override
            public void savepoint(Object savepoint) {
                laterSavepoints.add(savepoint);
            }

            @Override
            public void savepointRollback(Object savepoint) {
                // Rolling back to a savepoint established before this batch invalidates its events.
                if (!laterSavepoints.contains(savepoint)) {
                    rolledBack = true;
                }
            }

            @Override
            public void afterCommit() {
                if (!rolledBack) {
                    try {
                        executor.execute(() -> snapshot.forEach(NotificationService.this::send));
                    } catch (RuntimeException unavailable) {
                        snapshot.forEach(message -> logOutcome(message, "QUEUE_UNAVAILABLE"));
                    }
                }
            }
        });
    }

    private void send(NotificationMessage message) {
        try {
            if (users.findCurrentRole(message.recipientId()).orElse(null) != message.role()) {
                logOutcome(message, "SKIPPED_ROLE");
                return;
            }
            logOutcome(message, provider.send(message).name());
        } catch (RuntimeException failure) {
            logOutcome(message, "FAILED");
        }
    }

    private static void logOutcome(NotificationMessage message, String outcome) {
        for (Item event : message.events()) {
            if ("FAILED".equals(outcome) || "QUEUE_UNAVAILABLE".equals(outcome)) {
                LOG.warn("notification event={} reference={} recipientRole={} outcome={}",
                        event.type(), event.reference(), message.role(), outcome);
            } else {
                LOG.info("notification event={} reference={} recipientRole={} outcome={}",
                        event.type(), event.reference(), message.role(), outcome);
            }
        }
    }
}
