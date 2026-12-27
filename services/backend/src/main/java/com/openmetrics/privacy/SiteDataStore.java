package com.openmetrics.privacy;

import java.util.List;

/**
 * One store that holds a site's data, with its part of a site deletion (docs/ARCHITECTURE.md section 9.2, ADR 015):
 * deleting the data and then proving that none is left. Each store is one {@code deletion_tasks.store}. A new store
 * of site data joins the lifecycle with an implementation of this interface (section 13.3, item 7).
 */
interface SiteDataStore {

    /** The store's name in {@code deletion_tasks.store}. */
    String name();

    /**
     * Deletes the data of the requests' sites, or of their accounts for account deletions (only stores in
     * {@link DeletionRequests#ACCOUNT_STORES} get those). Called again when a deletion is retried, so it must be
     * repeatable.
     *
     * @param requests the deletion requests with a task in this store
     */
    void delete(List<DeletionRequest> requests);

    /** Whether deletions started earlier are still in progress, so verifying now would be too early. */
    default boolean busy() {
        return false;
    }

    /**
     * Whether this store's deletion for the request can be verified yet. While it cannot, the request stays
     * {@code verifying} and is checked again at the next verification, instead of failing.
     *
     * @param request a deletion request with a task in this store
     * @return {@code false} while verifying would be too early
     */
    default boolean settled(final DeletionRequest request) {
        return true;
    }

    /**
     * The verification: whether anything of the request's site, or account, is left in this store.
     *
     * @param request a deletion request with a task in this store
     * @return {@code true} if data remains
     */
    boolean holdsData(DeletionRequest request);
}
