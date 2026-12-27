package com.openmetrics.exports;

/** The export does not exist, ended too long ago, or belongs to a site the user cannot manage: {@code 404}. */
class ExportNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    ExportNotFoundException() {
        super("The export was not found.");
    }
}
