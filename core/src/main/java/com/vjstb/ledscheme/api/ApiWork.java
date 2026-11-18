package com.vjstb.ledscheme.api;

/** Work prepared on EDT from detached data, executed by the transport thread afterwards. */
@FunctionalInterface
public interface ApiWork {
    Object complete() throws Exception;
}
