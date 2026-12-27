package com.openmetrics;

import jakarta.validation.ConstraintViolationException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.exc.ValueInstantiationException;

/**
 * Maps request errors of the Management and Stats API to problem details with a reason code from
 * {@code contracts/reason-codes.yaml} (docs/ARCHITECTURE.md, section 10.3).
 *
 * <p>Every {@code validation_failed} answer lists each invalid field in {@code errors} ({@link FieldErrors}): the
 * generated API interfaces are {@code @Validated}, so constraint violations of parameters arrive as
 * {@link ConstraintViolationException} (without this handler they would be answered with {@code 500}); invalid
 * bodies as {@link MethodArgumentNotValidException}; rules checked by the modules as
 * {@link ValidationFailedException}.
 *
 * <p>A query parameter that cannot be converted to its type, such as an unknown {@code range}, is answered with
 * {@code validation_failed} and the parameter in {@code errors}; any other parameter (a malformed path ID) with
 * {@code bad_request}. The value is never repeated. A missing required query parameter is {@code validation_failed}
 * with the code {@code required}.
 *
 * <p>A path that no endpoint serves is answered with {@code unknown_endpoint} instead of Spring's default error
 * body. It differs from {@code not_found}, so clients can tell a missing endpoint from a missing resource.
 */
@RestControllerAdvice
class ApiExceptionHandler {

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ProblemDetail> parametersInvalid(final ConstraintViolationException exception) {
        return validationFailed(FieldErrors.ofViolations(exception.getConstraintViolations()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> bodyInvalid(final MethodArgumentNotValidException exception) {
        return validationFailed(FieldErrors.ofBindingResult(exception.getBindingResult()));
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ProblemDetail> methodInvalid(final HandlerMethodValidationException exception) {
        return validationFailed(FieldErrors.ofMethodValidation(exception));
    }

    @ExceptionHandler(ValidationFailedException.class)
    ResponseEntity<ProblemDetail> fieldsInvalid(final ValidationFailedException exception) {
        return validationFailed(exception.errors());
    }

    private static ResponseEntity<ProblemDetail> validationFailed(final List<FieldError> errors) {
        final String detail = switch (errors.size()) {
            case 0 -> "One or more fields of the request are invalid.";
            case 1 -> "1 field is invalid.";
            default -> errors.size() + " fields are invalid.";
        };
        final ProblemDetail problem = Problems.of(HttpStatus.UNPROCESSABLE_CONTENT, "validation_failed",
                "Request has invalid fields", detail);
        problem.setProperty("errors", errors);
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemDetail> typeMismatch(final MethodArgumentTypeMismatchException exception) {
        if (exception.getParameter().hasParameterAnnotation(RequestParam.class)) {
            return fieldsInvalid(new ValidationFailedException(new FieldError("#/query/" + exception.getName(),
                    FieldError.INVALID_FORMAT, exception.getName() + " has a value that is not allowed.")));
        }
        return problem(HttpStatus.BAD_REQUEST, "bad_request", "Request is malformed",
                exception.getName() + " has an invalid format.");
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    ResponseEntity<ProblemDetail> parameterMissing(final MissingServletRequestParameterException exception) {
        return fieldsInvalid(new ValidationFailedException(new FieldError("#/query/" + exception.getParameterName(),
                "required", exception.getParameterName() + " is required.")));
    }

    /**
     * A body that is not JSON is {@code 400 bad_request}. A member with a value outside its enumeration (for example
     * an unknown currency) is {@code 422 validation_failed} with the member's pointer and {@code invalid_format}, as
     * the contract says of invalid members; a member the API does not know is the same with {@code unknown_member}
     * (contracts/openapi.yaml, "Request bodies"). The value is never repeated.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> badRequest(final HttpMessageNotReadableException exception) {
        if (exception.getCause() instanceof final UnrecognizedPropertyException unknown) {
            return fieldsInvalid(new ValidationFailedException(new FieldError(pointer(unknown),
                    FieldError.UNKNOWN_MEMBER, "Is not a member of this request body.")));
        }
        final boolean enumeration = switch (exception.getCause()) {
            // An enumeration Jackson reads itself, or one with a @JsonCreator that refuses the value (generated models).
            case final InvalidFormatException invalid -> invalid.getTargetType() != null
                    && invalid.getTargetType().isEnum();
            case final ValueInstantiationException invalid -> invalid.getType() != null
                    && invalid.getType().isEnumType();
            case null, default -> false;
        };
        if (enumeration && !((JacksonException) exception.getCause()).getPath().isEmpty()) {
            return fieldsInvalid(new ValidationFailedException(new FieldError(
                    pointer((JacksonException) exception.getCause()), FieldError.INVALID_FORMAT,
                    "Has a value that is not allowed.")));
        }
        return problem(HttpStatus.BAD_REQUEST, "bad_request", "Request is malformed",
                "The request body could not be parsed.");
    }

    /** The JSON pointer of the member a Jackson error is about, for example {@code /steps/1/name}. */
    private static String pointer(final JacksonException exception) {
        final StringBuilder pointer = new StringBuilder();
        for (final JacksonException.Reference reference : exception.getPath()) {
            pointer.append('/').append(reference.getPropertyName() != null
                    ? reference.getPropertyName().replace("~", "~0").replace("/", "~1")
                    : String.valueOf(reference.getIndex()));
        }
        return pointer.toString();
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final NoResourceFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "unknown_endpoint", "Endpoint not found",
                "No endpoint serves this path.");
    }

    private static ResponseEntity<ProblemDetail> problem(
            final HttpStatus status, final String code, final String title, final String detail) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(status, code, title, detail));
    }
}
