package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.tea.model.ItemStackData;

public final class CraftResults {

    private CraftResults() {}

    private static <T> List<T> copy(List<T> values) {
        return values == null ? Collections.<T>emptyList() : Collections.unmodifiableList(new ArrayList<T>(values));
    }

    public static final class RecipeFind {

        public final List<RecipeDef> recipes;
        public final int total;
        public final int limit;

        public RecipeFind(List<RecipeDef> recipes, int total, int limit) {
            this.recipes = copy(recipes);
            this.total = total;
            this.limit = limit;
        }
    }

    public static final class PoolList {

        public final List<RecipeDef> recipes;
        public final List<String> unresolved;

        public PoolList(List<RecipeDef> recipes, List<String> unresolved) {
            this.recipes = copy(recipes);
            this.unresolved = copy(unresolved);
        }
    }

    public static final class PoolAdd {

        public final String recipeId;
        public final boolean added;

        public PoolAdd(String recipeId, boolean added) {
            this.recipeId = recipeId;
            this.added = added;
        }
    }

    public static final class PoolRemove {

        public final String recipeId;
        public final boolean removed;

        public PoolRemove(String recipeId, boolean removed) {
            this.recipeId = recipeId;
            this.removed = removed;
        }
    }

    public static final class PoolClear {

        public final int removed;

        public PoolClear(int removed) {
            this.removed = removed;
        }
    }

    public static final class PoolReload {

        public final int count;
        public final List<String> unresolved;

        public PoolReload(int count, List<String> unresolved) {
            this.count = count;
            this.unresolved = copy(unresolved);
        }
    }

    public static final class Order {

        public final String jobId;
        public final CraftPlan plan;

        public Order(String jobId, CraftPlan plan) {
            this.jobId = jobId;
            this.plan = plan;
        }
    }

    public static final class JobList {

        public final List<JobStatus> jobs;
        public final String activeJobId;

        public JobList(List<JobStatus> jobs, String activeJobId) {
            this.jobs = copy(jobs);
            this.activeJobId = activeJobId;
        }
    }

    public static final class JobCancel {

        public final boolean cancelled;

        public JobCancel(boolean cancelled) {
            this.cancelled = cancelled;
        }
    }

    public static final class JobStatus {

        public final String jobId;
        public final String state;
        public final String item;
        public final int count;
        public final int stepsDone;
        public final int stepsTotal;
        public final String currentStep;
        public final boolean resultReady;
        public final List<ItemStackData> delivered;
        public final List<ItemStackData> produced;
        public final List<ItemStackData> dropped;
        public final String error;

        public JobStatus(String jobId, String state, String item, int count, int stepsDone, int stepsTotal,
            String currentStep, boolean resultReady, List<ItemStackData> delivered, List<ItemStackData> produced,
            List<ItemStackData> dropped, String error) {
            this.jobId = jobId;
            this.state = state;
            this.item = item;
            this.count = count;
            this.stepsDone = stepsDone;
            this.stepsTotal = stepsTotal;
            this.currentStep = currentStep;
            this.resultReady = resultReady;
            this.delivered = copy(delivered);
            this.produced = copy(produced);
            this.dropped = copy(dropped);
            this.error = error == null ? "" : error;
        }
    }
}
