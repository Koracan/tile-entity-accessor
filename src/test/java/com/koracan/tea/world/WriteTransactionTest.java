package com.koracan.tea.world;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.TeaException;

public class WriteTransactionTest {

    @Test
    public void successAppliesInOrderAndCommitPreventsRollback() {
        List<String> events = new ArrayList<String>();
        WriteTransaction transaction = new WriteTransaction();
        transaction.apply("first", () -> events.add("apply-1"), () -> events.add("undo-1"));
        transaction.apply("second", () -> events.add("apply-2"), () -> events.add("undo-2"));
        assertEquals(2, transaction.mutationCount());
        transaction.commit();
        assertTrue(transaction.isCommitted());
        transaction.close();
        assertEquals(Arrays.asList("apply-1", "apply-2"), events);
    }

    @Test
    public void failureRollsBackAppliedMutationsInReverseOrder() {
        List<String> events = new ArrayList<String>();
        WriteTransaction transaction = new WriteTransaction();
        transaction.apply("first", () -> events.add("apply-1"), () -> events.add("undo-1"));
        transaction.apply("second", () -> events.add("apply-2"), () -> events.add("undo-2"));
        try {
            transaction.apply("broken", () -> {
                events.add("apply-3");
                throw new IllegalStateException("boom");
            }, () -> events.add("undo-3"));
            fail("expected failure");
        } catch (WriteTransactionException failure) {
            assertEquals(
                "boom",
                failure.failure()
                    .getMessage());
            assertTrue(failure.rollbackComplete());
            assertEquals(" (rolled back)", failure.note());
            assertTrue(
                failure.getMessage()
                    .contains("boom"));
            assertTrue(
                failure.getMessage()
                    .contains("rolled back"));
        }
        assertEquals(Arrays.asList("apply-1", "apply-2", "apply-3", "undo-2", "undo-1"), events);
        assertTrue(transaction.isClosed());
        assertTrue(transaction.isRolledBack());
    }

    @Test
    public void rollbackFailuresAreAggregatedInTheThrownError() {
        List<String> events = new ArrayList<String>();
        WriteTransaction transaction = new WriteTransaction();
        transaction.apply("first", () -> events.add("apply-1"), () -> {
            events.add("undo-1");
            throw new IllegalStateException("undo one failed");
        });
        transaction.apply("second", () -> events.add("apply-2"), () -> {
            events.add("undo-2");
            throw new IllegalStateException("undo two failed");
        });
        try {
            transaction.apply(
                "broken",
                () -> { throw new IllegalStateException("boom"); },
                () -> { throw new AssertionError("failed mutation must not be undone"); });
            fail("expected failure");
        } catch (WriteTransactionException failure) {
            assertEquals(
                2,
                failure.rollbackFailures()
                    .size());
            assertFalse(failure.rollbackComplete());
            String message = failure.getMessage();
            assertTrue(message.contains("boom"));
            assertTrue(message.contains("rollback incomplete"));
            assertTrue(message.contains("second: undo two failed"));
            assertTrue(message.contains("first: undo one failed"));
            assertTrue(
                failure.note()
                    .contains("rollback incomplete"));
        }
        assertEquals(Arrays.asList("apply-1", "apply-2", "undo-2", "undo-1"), events);
    }

    @Test
    public void failureExceptionCanPreserveTeaErrorCodeAndAppendNote() {
        WriteTransaction transaction = new WriteTransaction();
        try {
            transaction.apply("change", () -> { throw new TeaException(ErrorCodes.BAD_STATE, "bad state"); }, () -> {});
            fail("expected failure");
        } catch (WriteTransactionException failure) {
            TeaException converted = failure.toTeaException(ErrorCodes.INTERNAL, "ignored");
            assertEquals(ErrorCodes.BAD_STATE, converted.code);
            assertEquals("bad state (rolled back)", converted.getMessage());
        }
    }

    @Test
    public void dryRunNeverAppliesOrUndoes() {
        List<String> events = new ArrayList<String>();
        try (WriteTransaction transaction = WriteTransaction.dryRun()) {
            assertTrue(transaction.isDryRun());
            transaction.apply("first", () -> events.add("apply-1"), () -> events.add("undo-1"));
            transaction.apply("second", () -> events.add("apply-2"), () -> events.add("undo-2"));
            assertEquals(0, transaction.mutationCount());
        }
        assertTrue(events.isEmpty());
        WriteTransaction committedDryRun = new WriteTransaction(true);
        committedDryRun.apply("first", () -> events.add("apply"), () -> events.add("undo"));
        committedDryRun.commit();
        assertTrue(events.isEmpty());
    }

    @Test
    public void closeWithoutCommitRollsBackAndExplicitRollbackDoesToo() {
        List<String> events = new ArrayList<String>();
        try (WriteTransaction transaction = new WriteTransaction()) {
            transaction.apply("first", () -> events.add("apply-1"), () -> events.add("undo-1"));
            transaction.apply("second", () -> events.add("apply-2"), () -> events.add("undo-2"));
        }
        assertEquals(Arrays.asList("apply-1", "apply-2", "undo-2", "undo-1"), events);
        events.clear();
        WriteTransaction transaction = new WriteTransaction();
        transaction.apply("first", () -> events.add("apply-1"), () -> events.add("undo-1"));
        transaction.rollback();
        assertTrue(transaction.isRolledBack());
        assertEquals(Arrays.asList("apply-1", "undo-1"), events);
    }
}
