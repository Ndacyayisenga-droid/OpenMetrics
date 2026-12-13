package com.openelements.boundaryfixtures.internalaccess.orders;

import com.openelements.boundaryfixtures.internalaccess.billing.internal.InvoiceCalculator;

/** Uses an internal class of another module: a boundary violation. */
public class OrderService {

    /**
     * Returns the order total.
     *
     * @return the total
     */
    public int total() {
        return new InvoiceCalculator().total();
    }
}
