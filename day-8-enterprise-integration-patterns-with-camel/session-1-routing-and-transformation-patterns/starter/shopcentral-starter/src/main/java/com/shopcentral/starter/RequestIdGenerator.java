package com.shopcentral.starter;

/** Makes the id of a request that arrived without one. An application may declare its own bean of this type. */
@FunctionalInterface
public interface RequestIdGenerator {

    String next();
}
