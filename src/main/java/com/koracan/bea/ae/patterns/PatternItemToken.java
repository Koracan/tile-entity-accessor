package com.koracan.bea.ae.patterns;

/**
 * Opaque handle for one encoded pattern item inside a provider slot or AE network storage. The service layer passes
 * tokens around and never inspects their payload; the AE2 adapter wraps the live Minecraft {@code ItemStack}.
 */
public interface PatternItemToken {
}
