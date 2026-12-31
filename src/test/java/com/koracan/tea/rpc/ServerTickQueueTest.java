package com.koracan.tea.rpc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class ServerTickQueueTest {

    @Test
    public void submitRunsOnNextTickInOrder() {
        ServerTickQueue queue = new ServerTickQueue();
        List<Integer> order = new ArrayList<>();
        queue.submit(() -> order.add(1));
        queue.submit(() -> order.add(2));
        assertTrue(order.isEmpty());
        queue.runTick();
        assertEquals(Arrays.asList(1, 2), order);
        queue.runTick();
        assertEquals(Arrays.asList(1, 2), order);
        queue.submit(() -> order.add(3));
        queue.runTick();
        assertEquals(Arrays.asList(1, 2, 3), order);
    }

    @Test
    public void tickTaskRunsEveryTickAfterSubmittedWork() {
        ServerTickQueue queue = new ServerTickQueue();
        List<String> order = new ArrayList<>();
        queue.addTickTask(() -> order.add("tick"));
        queue.submit(() -> order.add("submitted"));
        queue.runTick();
        assertEquals(Arrays.asList("submitted", "tick"), order);
        queue.runTick();
        assertEquals(Arrays.asList("submitted", "tick", "tick"), order);
    }

    @Test
    public void taskSubmittedDuringTickWaitsForNextTick() {
        ServerTickQueue queue = new ServerTickQueue();
        List<String> order = new ArrayList<>();
        queue.submit(() -> {
            order.add("first");
            queue.submit(() -> order.add("late"));
        });
        queue.runTick();
        assertEquals(Arrays.asList("first"), order);
        queue.runTick();
        assertEquals(Arrays.asList("first", "late"), order);
    }

    @Test
    public void throwingTaskDoesNotStopQueueOrTickLoop() {
        ServerTickQueue queue = new ServerTickQueue();
        List<String> ran = new ArrayList<>();
        queue.submit(() -> {
            ran.add("submittedBefore");
            throw new RuntimeException("boom");
        });
        queue.submit(() -> ran.add("submittedAfter"));
        queue.addTickTask(() -> {
            ran.add("tickBefore");
            throw new IllegalStateException("tick boom");
        });
        queue.addTickTask(() -> ran.add("tickAfter"));
        queue.runTick();
        assertEquals(Arrays.asList("submittedBefore", "submittedAfter", "tickBefore", "tickAfter"), ran);
        queue.submit(() -> ran.add("nextTick"));
        queue.runTick();
        assertTrue(ran.contains("nextTick"));
    }

    @Test
    public void submitFromAnotherThreadIsDrainedOnTick() throws Exception {
        ServerTickQueue queue = new ServerTickQueue();
        List<String> ran = Collections.synchronizedList(new ArrayList<String>());
        Thread thread = new Thread(() -> queue.submit(() -> ran.add("fromThread")));
        thread.start();
        thread.join(5000);
        assertTrue(ran.isEmpty());
        queue.runTick();
        assertEquals(Arrays.asList("fromThread"), ran);
    }

    @Test(expected = NullPointerException.class)
    public void submitRejectsNull() {
        new ServerTickQueue().submit(null);
    }

    @Test(expected = NullPointerException.class)
    public void addTickTaskRejectsNull() {
        new ServerTickQueue().addTickTask(null);
    }

    @Test
    public void detachWithoutAttachIsSafe() {
        ServerTickQueue queue = new ServerTickQueue();
        assertFalse(queue.isAttached());
        queue.detach();
        assertFalse(queue.isAttached());
        queue.detach();
        assertFalse(queue.isAttached());
    }

    @Test
    public void budgetDefersRemainingTasksToNextTick() {
        final long[] now = new long[] { 0L };
        ServerTickQueue queue = new ServerTickQueue(100L, () -> now[0]);
        List<Integer> order = new ArrayList<>();
        queue.submit(() -> {
            order.add(1);
            now[0] += 60L;
        });
        queue.submit(() -> {
            order.add(2);
            now[0] += 60L;
        });
        queue.submit(() -> order.add(3));
        queue.runTick();
        assertEquals(Arrays.asList(1, 2), order);
        queue.runTick();
        assertEquals(Arrays.asList(1, 2, 3), order);
    }

    @Test
    public void submitRejectsWhenQueueIsFull() {
        ServerTickQueue queue = new ServerTickQueue(2, 1000L, () -> 0L);
        List<Integer> order = new ArrayList<>();
        assertTrue(queue.submit(() -> order.add(1)));
        assertTrue(queue.submit(() -> order.add(2)));
        assertFalse(queue.submit(() -> order.add(3)));
        queue.runTick();
        assertEquals(Arrays.asList(1, 2), order);
        assertTrue(queue.submit(() -> order.add(4)));
        queue.runTick();
        assertEquals(Arrays.asList(1, 2, 4), order);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNonPositiveCapacity() {
        new ServerTickQueue(0, 1000L, () -> 0L);
    }
}
