package io.github.gtnhqol;

import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.recipe.Recipe.RecipeId;

import java.util.*;

/** Order the existing NEI jobs without changing reservations, quantities or chosen recipes. */
final class ProductionOrder {
    private static final class Job {
        final Plan.Step step;
        final int index, rank;
        final BitSet inputs = new BitSet(), before = new BitSet();
        final boolean goal;

        Job(Plan.Step step, int index, boolean goal) {
            this.step = step;
            this.index = index;
            this.goal = goal;
            rank = FavoriteLibrary.rank(step.category);
        }

        boolean sibling(Job other) {
            return this == other
                    || (!FavoriteLibrary.NONE.equals(step.category)
                            && goal == other.goal
                            && step.category.equals(other.step.category));
        }

        boolean preferredTo(Job other, boolean continuing) {
            if (goal != other.goal) return !goal;
            // At a fork use the recipe whose remaining raw inputs are already
            // available. At a new branch resume a batch the player is carrying.
            if (continuing && step.shortages.size() != other.step.shortages.size())
                return step.shortages.size() < other.step.shortages.size();
            if (!continuing && (step.have > 0) != (other.step.have > 0)) return step.have > 0;
            return rank < other.rank;
        }
    }

    private final List<Job> jobs = new ArrayList<>();
    private final BitSet pending = new BitSet();
    private final List<Plan.Step> result = new ArrayList<>();

    private ProductionOrder(List<Plan.Step> steps, Set<RecipeId> targets) {
        // The NEI trace is already topological. Ignore back edges in malformed cycles.
        Map<RecipeId, Job> seen = new HashMap<>();
        for (Plan.Step step : steps) {
            Job job = new Job(step, jobs.size(), targets.contains(step.id));
            // NEI retains preferred ingredients even for a fully supplied output.
            // A shared precursor may still be needed by another branch, but must
            // not delay use of the finished batch already in the player's hands.
            for (BookmarkItem input :
                    step.runs > 0 ? step.visibleInputs : Collections.<BookmarkItem>emptyList()) {
                BookmarkItem producer = step.producers.get(input);
                Job parent = producer == null ? null : seen.get(producer.recipeId);
                if (parent == null) continue;
                job.inputs.set(parent.index);
                job.before.or(parent.before);
                job.before.set(parent.index);
            }
            seen.put(step.id, job);
            jobs.add(job);
            pending.set(job.index);
        }
    }

    static List<Plan.Step> arrange(List<Plan.Step> steps, Set<RecipeId> targets) {
        return new ProductionOrder(steps, targets).walk();
    }

    // Prefer a direct use of the last batch. Among alternatives prefer the
    // shortest remaining chain, then the user's category order, then NEI order.
    private Job next(BitSet batch) {
        Job best = null;
        int cost = Integer.MAX_VALUE;
        for (int i = pending.nextSetBit(0); i >= 0; i = pending.nextSetBit(i + 1)) {
            Job job = jobs.get(i);
            if (batch != null && !job.inputs.intersects(batch)) continue;
            int missing = job.before.cardinality();
            if (best == null
                    || missing < cost
                    || (missing == cost && job.preferredTo(best, batch != null))) {
                best = job;
                cost = missing;
            }
        }
        return best;
    }

    private BitSet batch(Job first, BitSet prep, boolean fresh) {
        BitSet batch = new BitSet();
        for (int i = pending.nextSetBit(0); i >= 0; i = pending.nextSetBit(i + 1)) {
            Job j = jobs.get(i);
            if (!first.sibling(j)) continue;
            BitSet outside = (BitSet) j.before.clone();
            outside.andNot(prep);
            outside.andNot(batch);
            // Let sibling recipes share a run, including a single preliminary
            // operation. Never move a supplier before something it consumes.
            if (outside.isEmpty()
                    || (fresh && outside.cardinality() == 1 && !j.before.intersects(batch))) {
                batch.set(i);
                prep.or(outside);
            }
        }
        return batch;
    }

    private void emit(BitSet picked) {
        if (picked.isEmpty()) return;
        for (int i = picked.nextSetBit(0); i >= 0; i = picked.nextSetBit(i + 1))
            result.add(jobs.get(i).step);
        pending.andNot(picked);
        for (int i = pending.nextSetBit(0); i >= 0; i = pending.nextSetBit(i + 1))
            jobs.get(i).before.andNot(picked);
    }

    private boolean singleBranch(BitSet sources) {
        boolean found = false;
        for (int i = sources.nextSetBit(0); i >= 0; i = sources.nextSetBit(i + 1)) {
            if (!jobs.get(i).before.isEmpty()) continue;
            if (found) return false;
            found = true;
        }
        return true;
    }

    private boolean independent(BitSet required, BitSet batch) {
        for (int i = required.nextSetBit(0); i >= 0; i = required.nextSetBit(i + 1))
            if (jobs.get(i).inputs.intersects(batch)) return false;
        return true;
    }

    private List<Plan.Step> walk() {
        Job first = next(null);
        boolean fresh = true;
        while (first != null) {
            BitSet prep = (BitSet) first.before.clone();
            BitSet batch = batch(first, prep, fresh);
            emit(prep);
            int start = result.size();
            emit(batch);
            first = next(batch);
            // Do not open several unrelated branches just to reach a distant assembly.
            if (first != null && !singleBranch(first.before)) first = null;
            // Prepare a complementary input (e.g. insulation) before the start
            // of a run so the batch can be consumed as soon as it is made.
            if (fresh
                    && first != null
                    && !first.before.isEmpty()
                    && independent(first.before, batch)) {
                emit((BitSet) first.before.clone());
                Collections.rotate(result.subList(start, result.size()), -batch.cardinality());
            }
            fresh = first == null;
            if (fresh) first = next(null);
        }
        return result;
    }
}
