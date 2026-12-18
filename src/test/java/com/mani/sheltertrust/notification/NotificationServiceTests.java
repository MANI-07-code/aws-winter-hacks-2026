package com.mani.sheltertrust.notification;

import com.mani.sheltertrust.entities.AllocationPlan;
import com.mani.sheltertrust.entities.AppUsers;
import com.mani.sheltertrust.entities.AssistanceRequest;
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.repositories.AppUsersRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayDeque;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class NotificationServiceTests {
    private final AppUsersRepository users = mock(AppUsersRepository.class);
    private final NotificationProvider provider = mock(NotificationProvider.class);
    private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
    private final NotificationService service = new NotificationService(users, provider, queue::add);
    private final UUID worker = UUID.randomUUID();

    @BeforeEach
    void begin() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
    }

    @AfterEach
    void end() {
        TransactionSynchronizationManager.clear();
    }

    @Test
    void immediateApprovalAndConfirmationShareOnePostCommitMessage() {
        when(users.findCurrentRole(worker)).thenReturn(Optional.of(Role.OUTREACH_WORKER));
        when(provider.send(any())).thenReturn(NotificationProvider.Outcome.SIMULATED);
        service.planApproved(plan(PlanStatus.CONFIRMED), 12);
        assertThat(queue).isEmpty();
        verifyNoInteractions(provider);
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        assertThat(queue).hasSize(1);
        queue.remove().run();
        verify(provider).send(argThat(message -> message.recipientId().equals(worker) && message.events().size() == 2
                && message.events().get(0).type() == NotificationEventType.ALLOCATION_PLAN_APPROVED
                && message.events().get(1).type() == NotificationEventType.ACCOMMODATION_CONFIRMED
                && message.body().contains("12 people")));
        verifyNoMoreInteractions(provider);
    }

    @Test
    void revokingTheRecipientRoleBeforeDeliverySkipsTheProvider() {
        when(users.findCurrentRole(worker)).thenReturn(Optional.of(Role.COORDINATOR));
        service.planApproved(plan(PlanStatus.APPROVED), 12);
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        queue.remove().run();
        verifyNoInteractions(provider);
    }

    @Test
    void rollbackToAnEarlierSavepointDiscardsItsNotification() {
        service.planApproved(plan(PlanStatus.APPROVED), 12);
        TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.savepointRollback(new Object()));
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        assertThat(queue).isEmpty();
        verifyNoInteractions(provider);
    }

    @Test
    void aSaturatedQueueCannotEscapeTheCommitCallback() {
        var saturated = new NotificationService(users, provider, task -> {
            throw new RejectedExecutionException("Fixture queue full");
        });
        saturated.planApproved(plan(PlanStatus.APPROVED), 12);
        assertThatCode(() -> TransactionSynchronizationManager.getSynchronizations()
                .forEach(TransactionSynchronization::afterCommit)).doesNotThrowAnyException();
        verifyNoInteractions(provider);
    }

    private AllocationPlan plan(PlanStatus status) {
        var owner = new AppUsers();
        owner.setId(worker);
        var request = new AssistanceRequest();
        request.setWorker(owner);
        var plan = new AllocationPlan();
        plan.setId(UUID.randomUUID());
        plan.setRequest(request);
        plan.setStatus(status);
        return plan;
    }
}
