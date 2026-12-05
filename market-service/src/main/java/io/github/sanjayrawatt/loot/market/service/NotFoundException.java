package io.github.sanjayrawatt.loot.market.service;

public class NotFoundException extends RuntimeException {

    public NotFoundException(String what) {
        super(what + " not found");
    }
}
