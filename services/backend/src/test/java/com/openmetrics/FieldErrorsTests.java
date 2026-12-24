package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotatedMethod;
import org.springframework.util.ReflectionUtils;
import org.springframework.validation.BindingResult;
import org.springframework.validation.beanvalidation.MethodValidationAdapter;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;
import org.springframework.validation.method.MethodValidationResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

/**
 * {@link FieldErrors} with real Bean Validation: an interface shaped like the generated API interfaces (constraints
 * and the parameter annotations on the interface, the implementation without them) and a body record with JSON names.
 */
class FieldErrorsTests {

    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();

    private static final Validator VALIDATOR = FACTORY.getValidator();

    @AfterAll
    static void close() {
        FACTORY.close();
    }

    /** Like a generated API interface. */
    interface ThingsApi {

        void updateThing(
                @Pattern(regexp = "^[a-z][a-z0-9_-]{0,31}$") @PathVariable("environment") String environment,
                @Min(1) @Max(100) @RequestParam(value = "limit", required = false) Integer limit,
                @Pattern(regexp = "^[\\x21-\\x7E]+$") @Size(min = 1, max = 255)
                @RequestHeader(value = "Idempotency-Key", required = false) @Nullable String idempotencyKey,
                @Valid @RequestBody ThingUpdate body);
    }

    /** Like a controller: implements the interface without repeating its annotations. */
    static class ThingsController implements ThingsApi {

        @Override
        public void updateThing(final String environment, final Integer limit, final @Nullable String idempotencyKey,
                final ThingUpdate body) {
        }
    }

    /** Like a generated model: a record with snake_case JSON names. */
    record ThingUpdate(
            @NotNull @Size(min = 1, max = 5) @JsonProperty("display_name") @Nullable String displayName,
            @NotNull @Size(min = 1, max = 3) @JsonProperty("hostnames")
            @Nullable Set<@Pattern(regexp = "^[a-z.]+$") String> hostnames,
            @Valid @JsonProperty("line_items") @Nullable List<LineItem> lineItems) {
    }

    record LineItem(@NotNull @Min(1) @JsonProperty("quantity_ordered") @Nullable Integer quantity) {
    }

    private static final ThingUpdate VALID_BODY =
            new ThingUpdate("Shop", new LinkedHashSet<>(List.of("shop.example")), List.of());

    private static Method updateThing() {
        return ReflectionUtils.findMethod(ThingsController.class, "updateThing", String.class, Integer.class,
                String.class, ThingUpdate.class);
    }

    private static Set<ConstraintViolation<ThingsController>> violations(final Object... arguments) {
        return VALIDATOR.forExecutables().validateParameters(new ThingsController(), updateThing(), arguments);
    }

    private static BindingResult bodyErrors(final ThingUpdate body) {
        final WebDataBinder binder = new WebDataBinder(body, "thingUpdate");
        new SpringValidatorAdapter(VALIDATOR).validate(body, binder.getBindingResult());
        return binder.getBindingResult();
    }

    @Nested
    class Parameters {

        @Test
        void shouldPointToAQueryParameterByItsName() {
            // WHEN
            final List<FieldError> errors = FieldErrors.ofViolations(violations("production", 0, null, VALID_BODY));

            // THEN
            assertThat(errors).as("errors")
                    .containsExactly(new FieldError("#/query/limit", "out_of_range", "limit must be at least 1."));
        }

        @Test
        void shouldPointToAHeaderByItsName() {
            // WHEN
            final List<FieldError> errors =
                    FieldErrors.ofViolations(violations("production", 10, "key with spaces", VALID_BODY));

            // THEN
            assertThat(errors).as("errors").containsExactly(new FieldError("#/header/Idempotency-Key",
                    FieldError.INVALID_FORMAT, "Idempotency-Key has an invalid format."));
        }

        @Test
        void shouldAnswerATooLongHeaderWithTooLong() {
            // WHEN
            final List<FieldError> errors =
                    FieldErrors.ofViolations(violations("production", 10, "k".repeat(256), VALID_BODY));

            // THEN
            assertThat(errors).as("errors").containsExactly(new FieldError("#/header/Idempotency-Key", "too_long",
                    "Idempotency-Key must have at most 255 characters."));
        }

        @Test
        void shouldPointToAPathParameterByItsName() {
            // WHEN
            final List<FieldError> errors = FieldErrors.ofViolations(violations("Prod!", 10, null, VALID_BODY));

            // THEN
            assertThat(errors).as("errors").containsExactly(
                    new FieldError("#/path/environment", FieldError.INVALID_FORMAT,
                            "environment has an invalid format."));
        }

        @Test
        void shouldListEveryInvalidParameterOrderedByPointer() {
            // WHEN
            final List<FieldError> errors =
                    FieldErrors.ofViolations(violations("Prod!", 1000, "k".repeat(256), VALID_BODY));

            // THEN
            assertThat(errors).as("errors").extracting(FieldError::pointer)
                    .containsExactly("#/header/Idempotency-Key", "#/path/environment", "#/query/limit");
        }

        @Test
        void shouldPointIntoACascadedBodyWithItsJsonNames() {
            // GIVEN
            final ThingUpdate body = new ThingUpdate(null, new LinkedHashSet<>(List.of("ok", "NOT OK")),
                    List.of(new LineItem(1), new LineItem(0)));

            // WHEN
            final List<FieldError> errors = FieldErrors.ofViolations(violations("production", 10, null, body));

            // THEN
            assertThat(errors).as("errors").containsExactly(
                    new FieldError("/display_name", "required", "display_name is required."),
                    new FieldError("/hostnames/1", FieldError.INVALID_FORMAT, "hostnames[1] has an invalid format."),
                    new FieldError("/line_items/1/quantity_ordered", "out_of_range",
                            "quantity_ordered must be at least 1."));
        }

        @Test
        void shouldAnswerSpringMethodValidationTheSameWay() {
            // GIVEN
            final Method method = updateThing();
            final MethodParameter[] parameters = new AnnotatedMethod(method).getMethodParameters();
            final MethodValidationResult result = new MethodValidationAdapter(VALIDATOR).validateArguments(
                    new ThingsController(), method, parameters,
                    new Object[] {"Prod!", 0, null, new ThingUpdate("Shop", new LinkedHashSet<>(List.of("BAD")),
                            null)},
                    new Class<?>[0]);

            // WHEN
            final List<FieldError> errors = FieldErrors.ofMethodValidation(new HandlerMethodValidationException(result));

            // THEN
            assertThat(errors).as("errors").containsExactly(
                    new FieldError("#/path/environment", FieldError.INVALID_FORMAT,
                            "environment has an invalid format."),
                    new FieldError("#/query/limit", "out_of_range", "limit must be at least 1."),
                    new FieldError("/hostnames/0", FieldError.INVALID_FORMAT, "hostnames[0] has an invalid format."));
        }
    }

    @Nested
    class Bodies {

        @Test
        void shouldPointToMembersWithTheirJsonNames() {
            // GIVEN
            final ThingUpdate body = new ThingUpdate("A much too long name", new LinkedHashSet<>(), null);

            // WHEN
            final List<FieldError> errors = FieldErrors.ofBindingResult(bodyErrors(body));

            // THEN
            assertThat(errors).as("errors").containsExactly(
                    new FieldError("/display_name", "too_long", "display_name must have at most 5 characters."),
                    new FieldError("/hostnames", "out_of_range", "hostnames must have at least 1 items."));
        }

        @Test
        void shouldPointToAnItemOfAnArrayReadIntoASet() {
            // GIVEN
            final ThingUpdate body =
                    new ThingUpdate("Shop", new LinkedHashSet<>(List.of("a.example", "b.example", "C_EXAMPLE")), null);

            // WHEN
            final List<FieldError> errors = FieldErrors.ofBindingResult(bodyErrors(body));

            // THEN
            assertThat(errors).as("errors").containsExactly(
                    new FieldError("/hostnames/2", FieldError.INVALID_FORMAT, "hostnames[2] has an invalid format."));
        }

        @Test
        void shouldPointToAMemberOfANestedObjectInAList() {
            // GIVEN
            final ThingUpdate body = new ThingUpdate("Shop", new LinkedHashSet<>(List.of("a.example")),
                    List.of(new LineItem(2), new LineItem(null), new LineItem(-1)));

            // WHEN
            final List<FieldError> errors = FieldErrors.ofBindingResult(bodyErrors(body));

            // THEN
            assertThat(errors).as("errors").containsExactly(
                    new FieldError("/line_items/1/quantity_ordered", "required", "quantity_ordered is required."),
                    new FieldError("/line_items/2/quantity_ordered", "out_of_range",
                            "quantity_ordered must be at least 1."));
        }

        @Test
        void shouldAnswerTooManyItemsWithTooLong() {
            // GIVEN
            final ThingUpdate body =
                    new ThingUpdate("Shop", new LinkedHashSet<>(List.of("a", "b", "c", "d")), null);

            // WHEN
            final List<FieldError> errors = FieldErrors.ofBindingResult(bodyErrors(body));

            // THEN
            assertThat(errors).as("errors")
                    .containsExactly(new FieldError("/hostnames", "too_long", "hostnames must have at most 3 items."));
        }

        @Test
        void shouldListAtMostOneHundredErrors() {
            // GIVEN
            final List<LineItem> items = new ArrayList<>();
            IntStream.range(0, 150).forEach(i -> items.add(new LineItem(0)));
            final ThingUpdate body = new ThingUpdate("Shop", new LinkedHashSet<>(List.of("a.example")), items);

            // WHEN
            final List<FieldError> errors = FieldErrors.ofBindingResult(bodyErrors(body));

            // THEN
            assertThat(errors).as("errors").hasSize(FieldErrors.MAX_ERRORS);
        }

        @Test
        void shouldNeverRepeatTheSubmittedValue() {
            // GIVEN
            final String secret = "Secret-Value-1234";
            final ThingUpdate body = new ThingUpdate(secret, new LinkedHashSet<>(List.of(secret)), null);

            // WHEN
            final List<FieldError> errors = FieldErrors.ofBindingResult(bodyErrors(body));

            // THEN
            assertThat(errors).as("errors").isNotEmpty()
                    .allSatisfy(error -> assertThat(error.detail()).as("detail of " + error.pointer())
                            .doesNotContain(secret));
        }
    }

    @Test
    void shouldFallBackToTheJavaNameWithoutJsonProperty() {
        // WHEN / THEN
        assertThat(FieldErrors.jsonName(LineItem.class, "quantity")).as("annotated").isEqualTo("quantity_ordered");
        assertThat(FieldErrors.jsonName(String.class, "nothing")).as("not annotated").isEqualTo("nothing");
    }
}
