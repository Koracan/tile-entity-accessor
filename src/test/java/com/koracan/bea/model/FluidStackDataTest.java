package com.koracan.bea.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.google.gson.JsonObject;

public class FluidStackDataTest {

    @Test
    public void fieldsWithAmountSameFluidAndJson() {
        FluidStackData water = new FluidStackData("water", 1000, "Water");
        assertEquals("water", water.fluid);
        assertEquals(1000, water.amount);
        assertEquals("Water", water.display);
        assertTrue(water.sameFluid(new FluidStackData("water", 1)));
        assertFalse(water.sameFluid(new FluidStackData("lava", 1000, "Lava")));
        assertFalse(water.sameFluid(null));

        FluidStackData half = water.withAmount(500);
        assertEquals("water", half.fluid);
        assertEquals(500, half.amount);
        assertEquals("Water", half.display);
        assertEquals(1000, water.amount);

        JsonObject json = water.toJson();
        assertEquals(
            "water",
            json.get("fluid")
                .getAsString());
        assertEquals(
            1000,
            json.get("amount")
                .getAsInt());
        assertEquals(
            "Water",
            json.get("display")
                .getAsString());

        JsonObject noDisplay = new FluidStackData("steam", 5).toJson();
        assertEquals(
            "steam",
            noDisplay.get("fluid")
                .getAsString());
        assertFalse(noDisplay.has("display"));

        FluidStackData nulls = new FluidStackData(null, 0, null);
        assertEquals("", nulls.fluid);
        assertEquals("", nulls.display);
    }

    @Test
    public void fluidQueryMatchesNameExactAndDisplayContains() {
        FluidStackData water = new FluidStackData("water", 10, "Distilled Water");
        assertTrue(FluidQuery.matches(water, null));
        assertTrue(FluidQuery.matches(water, ""));
        assertTrue(FluidQuery.matches(water, "water"));
        assertTrue(FluidQuery.matches(water, "WATER"));
        assertTrue(FluidQuery.matches(water, "distilled"));
        assertFalse(FluidQuery.matches(water, "xyz"));
        assertFalse(FluidQuery.matches(water, "lava"));
        assertFalse(FluidQuery.matches(null, "water"));
        assertTrue(FluidQuery.matches(null, null));
    }
}
