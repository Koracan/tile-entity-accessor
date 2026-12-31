package com.koracan.tea.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.RpcException;

public final class WriteTransactionException extends RuntimeException {

    private final Throwable failure;
    private final List<Throwable> rollbackFailures;
    private final String note;

    WriteTransactionException(Throwable failure, List<UndoFailure> undoFailures) {
        super(messageOf(failure) + buildNote(undoFailures));
        this.failure = failure;
        List<Throwable> causes = new ArrayList<Throwable>();
        for (UndoFailure undoFailure : undoFailures) {
            causes.add(undoFailure.cause);
        }
        this.rollbackFailures = Collections.unmodifiableList(causes);
        this.note = buildNote(undoFailures);
    }

    public Throwable failure() {
        return failure;
    }

    public List<Throwable> rollbackFailures() {
        return rollbackFailures;
    }

    public boolean rollbackComplete() {
        return rollbackFailures.isEmpty();
    }

    public String note() {
        return note;
    }

    public TeaException toTeaException(int fallbackCode, String prefix) {
        if (failure instanceof TeaException) {
            TeaException tea = (TeaException) failure;
            return new TeaException(tea.code, messageOf(tea) + note, tea);
        }
        String base = failure == null ? "transaction failed" : messageOf(failure);
        String message = prefix == null || prefix.isEmpty() ? base : prefix + ": " + base;
        return new TeaException(fallbackCode, message + note, failure);
    }

    public TeaException toTeaException(int fallbackCode) {
        return toTeaException(fallbackCode, null);
    }

    public RuntimeException toApplicationError(String prefix) {
        if (failure instanceof RpcException) {
            RpcException rpc = (RpcException) failure;
            return new RpcException(rpc.code, messageOf(rpc) + note, rpc.data);
        }
        return toTeaException(ErrorCodes.INTERNAL, prefix);
    }

    private static String messageOf(Throwable throwable) {
        if (throwable == null) return "transaction failed";
        String message = throwable.getMessage();
        return message == null || message.isEmpty() ? throwable.toString() : message;
    }

    private static String buildNote(List<UndoFailure> undoFailures) {
        if (undoFailures.isEmpty()) return " (rolled back)";
        StringBuilder note = new StringBuilder(" (rollback incomplete: ");
        for (int i = 0; i < undoFailures.size(); i++) {
            if (i > 0) note.append("; ");
            UndoFailure undoFailure = undoFailures.get(i);
            if (undoFailure.description != null && !undoFailure.description.isEmpty()) {
                note.append(undoFailure.description)
                    .append(": ");
            }
            note.append(messageOf(undoFailure.cause));
        }
        note.append(')');
        return note.toString();
    }

    static final class UndoFailure {

        final String description;
        final Throwable cause;

        UndoFailure(String description, Throwable cause) {
            this.description = description;
            this.cause = cause;
        }
    }
}
