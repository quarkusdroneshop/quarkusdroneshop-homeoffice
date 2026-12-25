package io.quarkusdroneshop.homeoffice.viewmodels;

import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection
public class PartRestockResult {

    public boolean success;

    public String message;

    public PartStockLevel level;

    public PartRestockResult() {
    }

    public PartRestockResult(boolean success, String message, PartStockLevel level) {
        this.success = success;
        this.message = message;
        this.level = level;
    }
}
