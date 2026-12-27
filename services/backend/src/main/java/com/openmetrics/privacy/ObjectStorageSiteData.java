package com.openmetrics.privacy;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.storage.ObjectStorage;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * A site's files in object storage, such as its exports: everything under {@link ObjectStorage#sitePrefix}. Download
 * links handed out earlier stop working with the files; copies already downloaded are outside our control (section
 * 9.2). Without object storage there are no files, so there is nothing to delete or verify.
 */
@Component
@OnlyInRoles(Role.WORKER)
class ObjectStorageSiteData implements SiteDataStore {

    private final ObjectStorage storage;

    ObjectStorageSiteData(final ObjectStorage storage) {
        this.storage = Objects.requireNonNull(storage, "storage must not be null");
    }

    @Override
    public String name() {
        return "object_storage";
    }

    @Override
    public void delete(final List<DeletionRequest> requests) {
        if (!storage.enabled()) {
            return;
        }
        for (final DeletionRequest request : requests) {
            if (request.siteId() != null && !request.isData()) {
                storage.deleteSite(request.siteId());
            }
        }
    }

    @Override
    public boolean holdsData(final DeletionRequest request) {
        return storage.enabled() && request.siteId() != null && !request.isData()
                && !storage.list(ObjectStorage.sitePrefix(request.siteId())).isEmpty();
    }
}
