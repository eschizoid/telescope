package io.github.eschizoid.telescope.shop;

record Message(String key, long timestamp, String actorId, Payload payload) {}
