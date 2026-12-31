package com.koracan.tea.world;

import java.util.ArrayList;
import java.util.List;

import com.koracan.tea.world.WriteTransactionException.UndoFailure;

public final class WriteTransaction implements AutoCloseable {

    private final boolean dryRun;
    private final List<Change> changes = new ArrayList<Change>();
    private boolean committed;
    private boolean closed;
    private boolean rolledBack;

    public WriteTransaction() {
        this(false);
    }

    public WriteTransaction(boolean dryRun) {
        this.dryRun = dryRun;
    }

    public static WriteTransaction of(boolean dryRun) {
        return new WriteTransaction(dryRun);
    }

    public static WriteTransaction dryRun() {
        return new WriteTransaction(true);
    }

    public boolean isDryRun() {
        return dryRun;
    }

    public boolean isCommitted() {
        return committed;
    }

    public boolean isClosed() {
        return closed;
    }

    public boolean isRolledBack() {
        return rolledBack;
    }

    public int mutationCount() {
        return changes.size();
    }

    public void apply(Runnable apply, Runnable undo) {
        apply("mutation", apply, undo);
    }

    public void apply(String description, Runnable apply, Runnable undo) {
        if (apply == null) throw new NullPointerException("apply");
        if (undo == null) throw new NullPointerException("undo");
        ensureOpen();
        if (dryRun) return;
        try {
            apply.run();
        } catch (RuntimeException failure) {
            List<UndoFailure> rollbackFailures = rollbackChanges();
            closed = true;
            rolledBack = true;
            throw new WriteTransactionException(failure, rollbackFailures);
        }
        changes.add(new Change(description == null ? "mutation" : description, undo));
    }

    public void commit() {
        ensureOpen();
        committed = true;
        closed = true;
        changes.clear();
    }

    public void rollback() {
        ensureOpen();
        closed = true;
        rolledBack = true;
        if (dryRun) {
            changes.clear();
            return;
        }
        List<UndoFailure> rollbackFailures = rollbackChanges();
        if (!rollbackFailures.isEmpty()) throw new WriteTransactionException(null, rollbackFailures);
    }

    @Override
    public void close() {
        if (closed) return;
        if (committed) {
            closed = true;
            return;
        }
        closed = true;
        rolledBack = true;
        if (dryRun) {
            changes.clear();
            return;
        }
        List<UndoFailure> rollbackFailures = rollbackChanges();
        if (!rollbackFailures.isEmpty()) throw new WriteTransactionException(null, rollbackFailures);
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException(committed ? "transaction already committed" : "transaction already closed");
        }
    }

    private List<UndoFailure> rollbackChanges() {
        List<UndoFailure> failures = new ArrayList<UndoFailure>();
        for (int i = changes.size() - 1; i >= 0; i--) {
            Change change = changes.get(i);
            try {
                change.undo.run();
            } catch (RuntimeException rollbackFailure) {
                failures.add(new UndoFailure(change.description, rollbackFailure));
            }
        }
        changes.clear();
        return failures;
    }

    private static final class Change {

        final String description;
        final Runnable undo;

        Change(String description, Runnable undo) {
            this.description = description;
            this.undo = undo;
        }
    }
}
