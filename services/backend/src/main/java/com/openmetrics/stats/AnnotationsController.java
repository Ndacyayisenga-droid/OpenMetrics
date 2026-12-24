package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.AnnotationsApi;
import com.openmetrics.api.model.Annotation;
import com.openmetrics.api.model.AnnotationCreate;
import com.openmetrics.api.model.AnnotationList;
import com.openmetrics.api.model.AnnotationUpdate;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.stats.AnnotationRepository.StoredAnnotation;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Annotations endpoints of the contract ({@link AnnotationsApi}): list, add, change and delete a site's
 * annotations. The {@code Idempotency-Key} header is handled before the request gets here (identity module).
 */
@RestController
@OnlyInRoles(Role.APP)
class AnnotationsController implements AnnotationsApi {

    private final UserProfiles userProfiles;

    private final Annotations annotations;

    AnnotationsController(final UserProfiles userProfiles, final Annotations annotations) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.annotations = Objects.requireNonNull(annotations, "annotations must not be null");
    }

    @Override
    public ResponseEntity<AnnotationList> listAnnotations(final UUID siteId) {
        return ResponseEntity.ok(new AnnotationList(annotations.list(userProfiles.current().id(), siteId).stream()
                .map(listed -> annotation(listed.annotation(), listed.editable())).toList()));
    }

    @Override
    public ResponseEntity<Annotation> createAnnotation(final UUID siteId, final AnnotationCreate annotationCreate,
            final @Nullable String idempotencyKey) {
        final StoredAnnotation created = annotations.create(userProfiles.current().id(), siteId,
                annotationCreate.date(), annotationCreate.text());
        return ResponseEntity.status(HttpStatus.CREATED).body(annotation(created, true));
    }

    @Override
    public ResponseEntity<Annotation> updateAnnotation(final UUID siteId, final UUID annotationId,
            final AnnotationUpdate annotationUpdate, final @Nullable String idempotencyKey) {
        final StoredAnnotation changed = annotations.update(userProfiles.current().id(), siteId, annotationId,
                annotationUpdate.date(), annotationUpdate.text());
        return ResponseEntity.ok(annotation(changed, true));
    }

    @Override
    public ResponseEntity<Void> deleteAnnotation(final UUID siteId, final UUID annotationId,
            final @Nullable String idempotencyKey) {
        annotations.delete(userProfiles.current().id(), siteId, annotationId);
        return ResponseEntity.noContent().build();
    }

    private static Annotation annotation(final StoredAnnotation annotation, final boolean editable) {
        return new Annotation(annotation.id(), annotation.date(), annotation.text(), editable,
                annotation.createdAt().atOffset(ZoneOffset.UTC));
    }
}
