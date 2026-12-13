package com.openelements.boundaryfixtures.publicaccess.orders;

import com.openelements.boundaryfixtures.publicaccess.billing.InvoiceService;

/** Uses the published interface of another module: allowed. */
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
