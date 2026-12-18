package com.mani.sheltertrust.service;

import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

final class WorkflowLockOrder {
    enum Row {
        REQUEST,
        PLAN,
        SHELTER,
        INVENTORY
    }

    private WorkflowLockOrder() {
    }

    static void beforeLock(Row row, UUID id) {
        State state = current();
        Key key = new Key(row, id);
        if (state.held.contains(key)) {
            return;
        }
        if (state.last != null && key.compareTo(state.last) < 0) {
            throw new InvalidBusinessOperationException("Workflow lock order violation: cannot acquire " + row
                    + " after " + state.last.row + "; run these operations in separate transactions");
        }
        state.held.add(key);
        state.last = key;
    }

    // Rows inserted in this transaction are already owned and invisible to other workflow calls.
    static void inserted(Row row, UUID id) {
        current().held.add(new Key(row, id));
    }

    private static State current() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("Workflow row locks require a writable Spring transaction");
        }
        for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            if (synchronization instanceof State state) {
                if (state.savepointRolledBack) {
                    throw new InvalidBusinessOperationException(
                            "Workflow locks cannot be acquired after a savepoint rollback; restart the transaction");
                }
                return state;
            }
        }
        State state = new State();
        TransactionSynchronizationManager.registerSynchronization(state);
        return state;
    }

    private record Key(Row row, UUID id) implements Comparable<Key> {
        @Override
        public int compareTo(Key other) {
            int byRow = row.compareTo(other.row);
            return byRow != 0 ? byRow : id.compareTo(other.id);
        }
    }

    private static final class State implements TransactionSynchronization {
        private final Set<Key> held = new HashSet<>();
        private Key last;
        private boolean savepointRolledBack;

        @Override
        public void savepointRollback(Object savepoint) {
            // PostgreSQL may have released locks taken after the savepoint.
            savepointRolledBack = true;
        }
    }
}
