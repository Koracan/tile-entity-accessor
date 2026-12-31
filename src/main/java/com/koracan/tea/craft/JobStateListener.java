package com.koracan.tea.craft;

public interface JobStateListener {

    void onJobState(String jobId, String state, String item, int count, String error);
}
