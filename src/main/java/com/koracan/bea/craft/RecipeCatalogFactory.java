package com.koracan.bea.craft;

/** Creates the recipe catalog lazily on the server tick thread. */
public interface RecipeCatalogFactory {

    RecipeCatalog create();
}
