package com.koracan.bea.craft;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

import com.koracan.bea.model.ItemStackData;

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
}
