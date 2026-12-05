package com.howard.simpinautounlock.core;

public interface BootEnvironment {
    enum StartupCard { ELIGIBLE, NOT_STARTUP_CARD, UNAVAILABLE }

    int bootCount();

    StartupCard claimStartupCard(int slotId, String iccid);
}
