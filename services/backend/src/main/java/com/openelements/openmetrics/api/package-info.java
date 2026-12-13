/**
 * The Management and Stats API contract: Spring interfaces (one per contract tag) and DTOs
 * generated from {@code contracts/openapi.yaml} into {@code target/generated-sources/openapi} on
 * every build (docs/ARCHITECTURE.md, section 10.3).
 *
 * <p>An open module: every module may use its interfaces and its {@code model} package. Controllers
 * implement the interfaces, so they cannot drift from the contract. Do not add hand-written types
 * here.
 */
@ApplicationModule(displayName = "API contract", type = ApplicationModule.Type.OPEN)
@NullMarked
package com.openelements.openmetrics.api;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
