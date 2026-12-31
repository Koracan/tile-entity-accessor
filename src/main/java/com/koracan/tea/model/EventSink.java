package com.koracan.tea.model;

import com.google.gson.JsonObject;

public interface EventSink {

    void publish(String type, JsonObject data, String... handles);
}
