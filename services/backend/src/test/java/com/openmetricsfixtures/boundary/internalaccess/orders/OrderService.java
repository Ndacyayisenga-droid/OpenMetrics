package com.openmetricsfixtures.boundary.internalaccess.orders;

import com.openmetricsfixtures.boundary.internalaccess.billing.internal.InvoiceCalculator;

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
