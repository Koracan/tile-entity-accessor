package com.koracan.tea.ae;

public final class AeNetworkPage {

    public final AeNetworkView view;
    public final AeTopologyQuery.Page page;

    public AeNetworkPage(AeNetworkView view, AeTopologyQuery.Page page) {
        this.view = view;
        this.page = page;
    }
}
