package com.openmetricsfixtures.boundary.publicaccess.orders;

import com.openmetricsfixtures.boundary.publicaccess.billing.InvoiceService;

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
