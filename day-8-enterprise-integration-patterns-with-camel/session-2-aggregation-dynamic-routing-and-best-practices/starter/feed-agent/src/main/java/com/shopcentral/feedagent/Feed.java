package com.shopcentral.feedagent;

import java.util.List;
import java.util.Map;

/**
 * A feed file as the agent reads it: who it is from, and its items, which the agent passes on without looking
 * inside. The agent shares no class with the catalogue; it knows the file's two fields and the API's address.
 */
public record Feed(String supplier, List<Map<String, Object>> items) {
}
