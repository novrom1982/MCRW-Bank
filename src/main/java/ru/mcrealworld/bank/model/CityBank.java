package ru.mcrealworld.bank.model;

import java.util.UUID;

public class CityBank {
    private final String name;
    private final UUID ownerUuid;
    private final String ownerName;
    private final long createdAtMillis;

    public CityBank(String name, UUID ownerUuid, String ownerName, long createdAtMillis) {
        this.name = name;
        this.ownerUuid = ownerUuid;
        this.ownerName = ownerName;
        this.createdAtMillis = createdAtMillis;
    }

    public String getName() { return name; }
    public UUID getOwnerUuid() { return ownerUuid; }
    public String getOwnerName() { return ownerName; }
    public long getCreatedAtMillis() { return createdAtMillis; }
}
