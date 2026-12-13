package com.openelements.boundaryfixtures.restricted.orders;

import com.openelements.boundaryfixtures.restricted.billing.InvoiceService;

/** Uses the published interface of a module it is not allowed to depend on: a violation. */
public class OrderService {

    /**
     * Returns the order total.
     *
     * @return the total
     */
    public int total() {
        return new InvoiceService().total();
    }
}
