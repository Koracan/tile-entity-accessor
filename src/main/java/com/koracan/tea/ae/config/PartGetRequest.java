package com.koracan.tea.ae.config;

public final class PartGetRequest {

    public final String node;

    public PartGetRequest(String node) {
        this.node = node == null ? "" : node;
    }
}
