package com.openmetrics.imports;

/** The request conflicts with the import's state, the limit of open imports, or a server without object storage ({@code 409 conflict}). */
class ImportConflictException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    ImportConflictException(final String message) {
        super(message);
    }
}
