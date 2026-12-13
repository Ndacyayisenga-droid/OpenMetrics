package com.openelements.openmetrics;

import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.core.type.filter.TypeFilter;
import org.springframework.util.ClassUtils;

/**
 * Keeps module components out of the application's component scan. Only each module's
 * {@link EnabledForRoles} configuration is found there; it scans its own package, so a module's
 * components load only in the roles that enable the module.
 */
class ModuleComponentsExcludeFilter implements TypeFilter {

    private static final String MODULES_PREFIX = OpenMetricsApplication.class.getPackageName() + ".";

    @Override
    public boolean match(final MetadataReader metadataReader, final MetadataReaderFactory metadataReaderFactory) {
        final String packageName = ClassUtils.getPackageName(metadataReader.getClassMetadata().getClassName());
        return packageName.startsWith(MODULES_PREFIX)
                && !metadataReader.getAnnotationMetadata().hasAnnotation(EnabledForRoles.class.getName());
    }
}
