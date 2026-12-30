package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;

/** Combines multiple catalogs (e.g. vanilla first, then GT machine recipes) preserving order. */
public final class CompositeRecipeCatalog implements RecipeCatalog {

    private final List<RecipeCatalog> catalogs;

    public CompositeRecipeCatalog(List<RecipeCatalog> catalogs) {
        List<RecipeCatalog> copy = new ArrayList<RecipeCatalog>();
        if (catalogs != null) {
            for (RecipeCatalog c : catalogs) {
                if (c != null) copy.add(c);
            }
        }
        this.catalogs = Collections.unmodifiableList(copy);
    }

    public CompositeRecipeCatalog(RecipeCatalog... catalogs) {
        this(catalogs == null ? Collections.<RecipeCatalog>emptyList() : Arrays.asList(catalogs));
    }

    @Override
    public List<RecipeDef> recipesFor(ItemStackData target) {
        List<RecipeDef> out = new ArrayList<RecipeDef>();
        for (RecipeCatalog c : catalogs) {
            List<RecipeDef> list = c.recipesFor(target);
            if (list != null) {
                for (RecipeDef r : list) {
                    if (r != null) out.add(r);
                }
            }
        }
        return Collections.unmodifiableList(out);
    }

    @Override
    public Collection<ItemStackData> knownItems() {
        LinkedHashMap<String, ItemStackData> known = new LinkedHashMap<String, ItemStackData>();
        for (RecipeCatalog c : catalogs) {
            Collection<ItemStackData> items = c.knownItems();
            if (items == null) continue;
            for (ItemStackData s : items) {
                if (s == null) continue;
                String key = StockSnapshot.keyOf(s);
                if (!known.containsKey(key)) known.put(key, s);
            }
        }
        return new ArrayList<ItemStackData>(known.values());
    }

    @Override
    public Collection<ItemStackData> knownInputItems() {
        LinkedHashMap<String, ItemStackData> known = new LinkedHashMap<String, ItemStackData>();
        for (RecipeCatalog c : catalogs) {
            Collection<ItemStackData> items = c.knownInputItems();
            if (items == null) continue;
            for (ItemStackData s : items) {
                if (s == null) continue;
                String key = s.item + "\u0000" + s.meta;
                if (!known.containsKey(key)) known.put(key, s);
            }
        }
        return new ArrayList<ItemStackData>(known.values());
    }

    @Override
    public List<ItemStackData> matchingPrototypes(ItemQuery.Compiled query, boolean usesInputs) {
        List<ItemStackData> out = new ArrayList<ItemStackData>();
        for (RecipeCatalog c : catalogs) {
            List<ItemStackData> list = c.matchingPrototypes(query, usesInputs);
            if (list == null) continue;
            for (ItemStackData proto : list) {
                if (proto != null) out.add(proto);
            }
        }
        return out;
    }

    @Override
    public List<RecipeDef> recipesUsing(ItemStackData target) {
        LinkedHashMap<String, RecipeDef> out = new LinkedHashMap<String, RecipeDef>();
        for (RecipeCatalog c : catalogs) {
            List<RecipeDef> list = c.recipesUsing(target);
            if (list == null) continue;
            for (RecipeDef r : list) {
                if (r != null && !out.containsKey(r.id)) out.put(r.id, r);
            }
        }
        return Collections.unmodifiableList(new ArrayList<RecipeDef>(out.values()));
    }

    @Override
    public List<RecipeDef> recipesUsingOre(String oreName) {
        if (oreName == null || oreName.isEmpty()) return Collections.emptyList();
        LinkedHashMap<String, RecipeDef> out = new LinkedHashMap<String, RecipeDef>();
        for (RecipeCatalog c : catalogs) {
            List<RecipeDef> list = c.recipesUsingOre(oreName);
            if (list == null) continue;
            for (RecipeDef r : list) {
                if (r != null && !out.containsKey(r.id)) out.put(r.id, r);
            }
        }
        return Collections.unmodifiableList(new ArrayList<RecipeDef>(out.values()));
    }

    @Override
    public List<RecipeDef> recipesUsingPrototypes(List<ItemStackData> targets) {
        List<RecipeDef> out = new ArrayList<RecipeDef>();
        for (RecipeCatalog c : catalogs) {
            List<RecipeDef> list = c.recipesUsingPrototypes(targets);
            if (list == null) continue;
            for (RecipeDef r : list) {
                if (r != null) out.add(r);
            }
        }
        return out;
    }

    @Override
    public List<String> knownRecipeMaps() {
        List<String> out = new ArrayList<String>();
        for (RecipeCatalog c : catalogs) {
            List<String> maps = c.knownRecipeMaps();
            if (maps != null) {
                for (String m : maps) {
                    if (m != null && !out.contains(m)) out.add(m);
                }
            }
        }
        return Collections.unmodifiableList(out);
    }

    @Override
    public Collection<RecipeDef> allRecipes() {
        LinkedHashMap<String, RecipeDef> all = new LinkedHashMap<String, RecipeDef>();
        for (RecipeCatalog c : catalogs) {
            Collection<RecipeDef> recipes = c.allRecipes();
            if (recipes == null) continue;
            for (RecipeDef r : recipes) {
                if (r != null && !all.containsKey(r.id)) all.put(r.id, r);
            }
        }
        return new ArrayList<RecipeDef>(all.values());
    }

    @Override
    public RecipeDef recipeById(String id) {
        if (id == null) return null;
        for (RecipeCatalog c : catalogs) {
            RecipeDef r = c.recipeById(id);
            if (r != null) return r;
        }
        return null;
    }
}
