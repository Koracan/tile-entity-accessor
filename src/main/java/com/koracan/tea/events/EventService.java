package com.koracan.tea.events;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import com.koracan.tea.rpc.TickQueue;

public final class EventService {

    private final EventLog log;
    private final List<Waiter> waiters = new ArrayList<Waiter>();

    public EventService(EventLog log, TickQueue tickQueue) {
        this(log);
        if (tickQueue != null) tickQueue.addTickTask(this::onTick);
    }

    public EventService(EventLog log) {
        this.log = Objects.requireNonNull(log, "log");
        log.addListener(this::onEvent);
    }

    public void onTick() {
        if (waiters.isEmpty()) return;
        long now = log.currentTick();
        for (Waiter waiter : new ArrayList<Waiter>(waiters)) {
            if (waiter.done) continue;
            List<Event> found = log.poll(waiter.after, waiter.filter, waiter.limit);
            if (!found.isEmpty()) {
                complete(waiter, found, false);
            } else if (now >= waiter.deadline) {
                complete(waiter, Collections.<Event>emptyList(), true);
            }
        }
    }

    public CompletionStage<EventPollResult> poll(EventPollRequest request, String connectionId,
        Runnable ensureCloseHook) {
        long after = request.after == null ? log.currentSeq() : request.after.longValue();
        EventFilter filter = new EventFilter(request.types, request.handles);
        List<Event> found = log.poll(after, filter, request.limit);
        if (!found.isEmpty() || request.timeoutTicks <= 0) {
            return CompletableFuture.completedFuture(pollResult(found, after, false));
        }
        if (ensureCloseHook != null) ensureCloseHook.run();
        long now = log.currentTick();
        long deadline = request.timeoutTicks > Long.MAX_VALUE - now ? Long.MAX_VALUE : now + request.timeoutTicks;
        Waiter waiter = new Waiter(connectionId, after, filter, request.limit, deadline);
        waiters.add(waiter);
        return waiter.future;
    }

    public void onConnectionClosed(String connectionId) {
        if (waiters.isEmpty()) return;
        for (Waiter waiter : new ArrayList<Waiter>(waiters)) {
            if (!waiter.done && connectionId.equals(waiter.connectionId)) {
                complete(waiter, Collections.<Event>emptyList(), true);
            }
        }
    }

    private void onEvent(Event event) {
        if (waiters.isEmpty()) return;
        for (Waiter waiter : new ArrayList<Waiter>(waiters)) {
            if (waiter.done) continue;
            if (event.seq <= waiter.after || !waiter.filter.matches(event)) continue;
            complete(waiter, log.poll(waiter.after, waiter.filter, waiter.limit), false);
        }
    }

    private void complete(Waiter waiter, List<Event> events, boolean timedOut) {
        if (waiter.done) return;
        waiter.done = true;
        waiters.remove(waiter);
        waiter.future.complete(pollResult(events, waiter.after, timedOut));
    }

    private static EventPollResult pollResult(List<Event> events, long after, boolean timedOut) {
        long nextSeq = after;
        for (Event event : events) nextSeq = event.seq;
        return new EventPollResult(events, nextSeq, timedOut);
    }

    private static final class Waiter {

        final String connectionId;
        final long after;
        final EventFilter filter;
        final int limit;
        final long deadline;
        final CompletableFuture<EventPollResult> future = new CompletableFuture<EventPollResult>();
        boolean done;

        Waiter(String connectionId, long after, EventFilter filter, int limit, long deadline) {
            this.connectionId = connectionId;
            this.after = after;
            this.filter = filter;
            this.limit = limit;
            this.deadline = deadline;
        }
    }
}
