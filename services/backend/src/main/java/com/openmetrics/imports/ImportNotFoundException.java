package com.openmetrics.imports;

/** The import does not exist, or belongs to a site the user cannot manage: {@code 404}. */
class ImportNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    ImportNotFoundException() {
        super("The import was not found.");
    }
}
