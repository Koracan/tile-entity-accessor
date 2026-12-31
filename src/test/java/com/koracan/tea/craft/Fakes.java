package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.google.gson.JsonObject;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ContainerRef;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.EventSink;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.MachineState;
import com.koracan.tea.model.PartInfo;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.SlotAccess;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcContext;

/** Shared fakes for craft package unit tests. */
final class Fakes {

    private Fakes() {}

    static ItemStackData stack(String item, int meta, int count) {
        return new ItemStackData(item, meta, count, "", null, "");
    }

    static ItemStackData stack(String item, int count) {
        return stack(item, 0, count);
    }

    static final class FakeSlot implements SlotAccess {

        final String ownerHandle;
        final int index;
        final String role;
        final String label;
        int capacity = 64;
        boolean canInsert = true;
        boolean canExtract = true;
        int setFailures = 0;
        ItemStackData stack;

        FakeSlot(String ownerHandle, int index, String role) {
            this.ownerHandle = ownerHandle;
            this.index = index;
            this.role = role;
            this.label = role + " slot " + index;
        }

        @Override
        public String ownerHandle() {
            return ownerHandle;
        }

        @Override
        public int index() {
            return index;
        }

        @Override
        public String role() {
            return role;
        }

        @Override
        public String label() {
            return label;
        }

        @Override
        public int capacity() {
            return capacity;
        }

        @Override
        public boolean canInsert() {
            return canInsert;
        }

        @Override
        public boolean canExtract() {
            return canExtract;
        }

        @Override
        public ItemStackData get() {
            return stack;
        }

        @Override
        public void set(ItemStackData stack) {
            if (setFailures > 0) {
                setFailures--;
                throw new IllegalStateException("slot write failed");
            }
            this.stack = stack;
        }
    }

    static class FakeContainer implements ContainerAccess {

        final String handle;
        final String kind;
        final String name;
        final Pos pos;
        MachineState machineState;
        final List<SlotAccess> slots = new ArrayList<SlotAccess>();
        final List<String> recipeMapIds = new ArrayList<String>();
        final List<PartInfo> parts = new ArrayList<PartInfo>();

        FakeContainer(String handle, String kind, String name, Pos pos, MachineState machineState) {
            this.handle = handle;
            this.kind = kind;
            this.name = name;
            this.pos = pos;
            this.machineState = machineState;
            this.parts.add(new PartInfo(handle, name, kind));
        }

        FakeSlot addSlot(int index, String role, ItemStackData initial) {
            FakeSlot slot = new FakeSlot(handle, index, role);
            slot.stack = initial;
            slots.add(slot);
            return slot;
        }

        FakeSlot slot(int index) {
            return (FakeSlot) slots.get(index);
        }

        @Override
        public String handle() {
            return handle;
        }

        @Override
        public String kind() {
            return kind;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public Pos pos() {
            return pos;
        }

        @Override
        public MachineState machine() {
            return machineState;
        }

        @Override
        public List<PartInfo> parts() {
            return parts;
        }

        @Override
        public List<String> recipeMapIds() {
            return recipeMapIds;
        }

        @Override
        public List<SlotAccess> slots() {
            return slots;
        }
    }

    static final class FakeWorldGateway implements WorldGateway {

        long time = 0;
        final Map<String, FakeContainer> containers = new LinkedHashMap<String, FakeContainer>();

        FakeContainer add(FakeContainer container) {
            containers.put(container.handle(), container);
            return container;
        }

        void remove(String handle) {
            containers.remove(handle);
        }

        @Override
        public long gameTime() {
            return time;
        }

        @Override
        public List<ContainerRef> listLoaded() {
            List<ContainerRef> out = new ArrayList<ContainerRef>();
            for (FakeContainer c : containers.values()) {
                out.add(new ContainerRef(c.handle(), c.kind(), c.name(), c.pos(), c.machine()));
            }
            return out;
        }

        @Override
        public ContainerAccess open(String handle) throws TeaException {
            FakeContainer c = containers.get(handle);
            if (c == null) throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown handle: " + handle);
            return c;
        }

        @Override
        public Optional<ContainerAccess> openIfPresent(String handle) {
            return Optional.<ContainerAccess>ofNullable(containers.get(handle));
        }
    }

    static final class RecordingEventSink implements EventSink {

        static final class Event {

            final String type;
            final JsonObject data;
            final String[] handles;

            Event(String type, JsonObject data, String[] handles) {
                this.type = type;
                this.data = data;
                this.handles = handles;
            }
        }

        final List<Event> events = new ArrayList<Event>();

        @Override
        public void publish(String type, JsonObject data, String... handles) {
            events.add(new Event(type, data, handles));
        }

        List<String> jobStates() {
            List<String> states = new ArrayList<String>();
            for (Event e : events) {
                if ("job.state".equals(e.type)) states.add(
                    e.data.get("state")
                        .getAsString());
            }
            return states;
        }
    }

    static final class FakeDropSink implements ItemDropSink {

        static final class Drop {

            final Pos pos;
            final ItemStackData stack;

            Drop(Pos pos, ItemStackData stack) {
                this.pos = pos;
                this.stack = stack;
            }
        }

        final List<Drop> drops = new ArrayList<Drop>();

        @Override
        public void drop(Pos pos, ItemStackData stack) {
            drops.add(new Drop(pos, stack));
        }
    }

    static final class TestApiRegistry implements ApiRegistry {

        final Map<String, RawRpcMethod> methods = new LinkedHashMap<String, RawRpcMethod>();

        @Override
        public void register(String method, RawRpcMethod implementation) {
            methods.put(method, implementation);
        }

        JsonObject callJson(String method, JsonObject params) throws Exception {
            Object result = methods.get(method)
                .invoke(params, new RpcContext() {

                    @Override
                    public String connectionId() {
                        return "test";
                    }

                    @Override
                    public void notify(String method, JsonObject params) {}

                    @Override
                    public void onClose(Runnable callback) {}
                });
            return (JsonObject) result;
        }
    }

    static final class TestCatalog implements RecipeCatalog {

        final ItemLookup lookup;
        final RecipeIndex index;

        TestCatalog(ItemLookup lookup) {
            this.lookup = lookup == null ? ItemLookup.empty() : lookup;
            this.index = new RecipeIndex(this.lookup);
        }

        TestCatalog add(RecipeDef... defs) {
            for (RecipeDef def : defs) index.add(def);
            return this;
        }

        @Override
        public List<RecipeDef> recipesFor(ItemStackData target) {
            return index.recipesFor(target);
        }

        @Override
        public List<RecipeDef> recipesUsing(ItemStackData target) {
            return index.recipesUsing(target);
        }

        @Override
        public java.util.Collection<ItemStackData> knownItems() {
            return index.knownItems();
        }

        @Override
        public java.util.Collection<ItemStackData> knownInputItems() {
            return index.knownInputItems();
        }

        @Override
        public List<ItemStackData> matchingPrototypes(ItemQuery.Compiled query, boolean usesInputs) {
            return index.findMatchingPrototypes(query, usesInputs);
        }

        @Override
        public List<RecipeDef> recipesUsingPrototypes(List<ItemStackData> targets) {
            return index.findRecipesUsingPrototypes(targets);
        }

        @Override
        public java.util.Collection<RecipeDef> allRecipes() {
            return index.allRecipes();
        }

        @Override
        public RecipeDef recipeById(String id) {
            return index.recipeById(id);
        }
    }

    static MachineState machineState(boolean formed, boolean running, String error, String reason) {
        return new MachineState(formed, running, running, 0, 0, error, reason, new JsonObject());
    }

    static List<ItemStackData> only(ItemStackData... stacks) {
        List<ItemStackData> list = new ArrayList<ItemStackData>();
        Collections.addAll(list, stacks);
        return list;
    }
}
