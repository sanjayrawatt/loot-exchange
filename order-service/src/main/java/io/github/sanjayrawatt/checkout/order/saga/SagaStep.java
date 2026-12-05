package io.github.sanjayrawatt.checkout.order.saga;

import io.github.sanjayrawatt.checkout.contracts.InventoryCommand;
import io.github.sanjayrawatt.checkout.contracts.PaymentCommand;

import java.util.List;

public record SagaStep(boolean ignored, String description, List<InventoryCommand> inventoryCommands,
                       List<PaymentCommand> paymentCommands) {

    public SagaStep {
        inventoryCommands = List.copyOf(inventoryCommands);
        paymentCommands = List.copyOf(paymentCommands);
    }

    public static SagaStep applied(String description, List<InventoryCommand> inventory, List<PaymentCommand> payment) {
        return new SagaStep(false, description, inventory, payment);
    }

    public static SagaStep ignored(String why) {
        return new SagaStep(true, why, List.of(), List.of());
    }
}
