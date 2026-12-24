package com.openmetrics;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Negative;
import jakarta.validation.constraints.NegativeOrZero;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotatedMethod;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;
import org.springframework.validation.BindingResult;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

/**
 * The {@code errors} array of a {@code validation_failed} response, built from Bean Validation constraint violations
 * (contracts/problem-details.schema.json {@code FieldError}, contracts/reason-codes.md; issue #148).
 *
 * <ul>
 *   <li><b>Pointer:</b> a JSON Pointer to the body member with its JSON names ({@code /hostnames/0}), or
 *       {@code #/query/<name>}, {@code #/header/<name>} or {@code #/path/<name>} for a parameter, with the name the
 *       contract gives it.
 *   <li><b>Code:</b> {@code required} (not null, not blank, not empty), {@code too_long} (more characters or items
 *       than allowed), {@code out_of_range} (a number outside its limits, or fewer items than required) and
 *       {@code invalid_format} (a pattern, too few characters, or any other constraint).
 *   <li><b>Detail:</b> names the field and the limit, never the submitted value.
 * </ul>
 *
 * <p>At most {@value #MAX_ERRORS} entries, ordered by pointer, so the answer does not depend on the order in which
 * the validator found them.
 */
final class FieldErrors {

    /** The most entries in one response (the contract's {@code maxItems}). */
    static final int MAX_ERRORS = 100;

    private FieldErrors() {
    }

    /**
     * Returns the errors of violations of method parameters, as thrown for the {@code @Validated} API interfaces.
     *
     * @param violations the violations
     * @return the errors, at most {@value #MAX_ERRORS}
     */
    static List<FieldError> ofViolations(final Collection<? extends ConstraintViolation<?>> violations) {
        Objects.requireNonNull(violations, "violations must not be null");
        final List<FieldError> errors = new ArrayList<>();
        for (final ConstraintViolation<?> violation : violations) {
            errors.add(ofViolation(violation, null));
        }
        return sorted(errors);
    }

    /**
     * Returns the errors of an invalid request body.
     *
     * @param result the body's validation result
     * @return the errors, at most {@value #MAX_ERRORS}
     */
    static List<FieldError> ofBindingResult(final BindingResult result) {
        Objects.requireNonNull(result, "result must not be null");
        final List<FieldError> errors = new ArrayList<>();
        for (final ObjectError error : result.getAllErrors()) {
            errors.add(ofResolvable(error, Location.BODY));
        }
        return sorted(errors);
    }

    /**
     * Returns the errors of Spring MVC's own method validation.
     *
     * @param exception the exception
     * @return the errors, at most {@value #MAX_ERRORS}
     */
    static List<FieldError> ofMethodValidation(final HandlerMethodValidationException exception) {
        Objects.requireNonNull(exception, "exception must not be null");
        final List<FieldError> errors = new ArrayList<>();
        for (final ParameterValidationResult result : exception.getParameterValidationResults()) {
            final Location location = Location.of(result.getMethodParameter());
            final List<? extends MessageSourceResolvable> resolvables = result instanceof ParameterErrors parameterErrors
                    ? parameterErrors.getAllErrors() : result.getResolvableErrors();
            for (final MessageSourceResolvable resolvable : resolvables) {
                final ConstraintViolation<?> violation = violation(result, resolvable);
                errors.add(violation == null ? ofResolvable(resolvable, location) : ofViolation(violation, location));
            }
        }
        return sorted(errors);
    }

    private static @Nullable ConstraintViolation<?> violation(final ParameterValidationResult result,
            final MessageSourceResolvable resolvable) {
        try {
            return result.unwrap(resolvable, ConstraintViolation.class);
        } catch (final IllegalArgumentException notAViolation) {
            return null;
        }
    }

    private static FieldError ofResolvable(final MessageSourceResolvable resolvable, final @Nullable Location location) {
        if (resolvable instanceof ObjectError error && error.contains(ConstraintViolation.class)) {
            return ofViolation(error.unwrap(ConstraintViolation.class), location);
        }
        // A rule without a constraint violation, for example a type conversion: name the field only.
        final Location where = location == null ? Location.BODY : location;
        final String pointer = where.prefix().isEmpty()
                && resolvable instanceof org.springframework.validation.FieldError fieldError
                ? "/" + fieldError.getField().replace('.', '/') : where.prefix();
        return new FieldError(pointer, FieldError.INVALID_FORMAT, where.name() + " is invalid.");
    }

    /**
     * Builds the error of one violation.
     *
     * @param location where the validated value is in the request; {@code null} to take it from the violation (the
     *     parameter of a method violation, otherwise the body)
     */
    private static FieldError ofViolation(final ConstraintViolation<?> violation, final @Nullable Location location) {
        final List<Path.Node> nodes = nodes(violation.getPropertyPath());
        // A method violation: [method, parameter, members of the parameter's value...]
        if (nodes.size() >= 2 && nodes.get(0).getKind() == ElementKind.METHOD
                && nodes.get(1).getKind() == ElementKind.PARAMETER) {
            final Path.MethodNode method = nodes.get(0).as(Path.MethodNode.class);
            final Path.ParameterNode parameter = nodes.get(1).as(Path.ParameterNode.class);
            Location where = location;
            if (where == null) {
                final MethodParameter methodParameter = methodParameter(violation.getRootBeanClass(), method,
                        parameter.getParameterIndex());
                where = methodParameter == null
                        ? new Location("#/query/" + escape(parameter.getName()), parameter.getName())
                        : Location.of(methodParameter);
            }
            final Object @Nullable [] arguments = violation.getExecutableParameters();
            final Object value = arguments == null || parameter.getParameterIndex() >= arguments.length
                    ? null : arguments[parameter.getParameterIndex()];
            return of(violation, where, value, nodes.subList(2, nodes.size()));
        }
        return of(violation, location == null ? Location.BODY : location, violation.getRootBean(), nodes);
    }

    private static @Nullable MethodParameter methodParameter(final Class<?> beanClass, final Path.MethodNode node,
            final int index) {
        final Method method = ReflectionUtils.findMethod(ClassUtils.getUserClass(beanClass), node.getName(),
                node.getParameterTypes().toArray(Class<?>[]::new));
        if (method == null || index >= method.getParameterCount()) {
            return null;
        }
        // AnnotatedMethod also finds the annotations declared on the generated interface.
        return new AnnotatedMethod(method).getMethodParameters()[index];
    }

    /**
     * Builds the error of a violation in a value.
     *
     * @param location where the value is in the request
     * @param root the value, where the member path starts
     * @param members the member path inside the value
     */
    private static FieldError of(final ConstraintViolation<?> violation, final Location location,
            final @Nullable Object root, final List<Path.Node> members) {
        final StringBuilder pointer = new StringBuilder(location.prefix());
        String label = location.name();
        @Nullable Object value = root;
        for (final Path.Node node : members) {
            if (node.isInIterable()) {
                final String segment = elementSegment(node, value, violation);
                pointer.append('/').append(segment);
                label = label + "[" + segment + "]";
                value = element(value, node, segment);
            }
            if (node.getKind() == ElementKind.PROPERTY && node.getName() != null) {
                final String jsonName = value == null ? node.getName() : jsonName(value.getClass(), node.getName());
                pointer.append('/').append(escape(jsonName));
                label = jsonName;
                value = propertyValue(node);
            }
        }
        final Annotation constraint = violation.getConstraintDescriptor().getAnnotation();
        return describe(pointer.toString(), label, constraint, violation.getInvalidValue());
    }

    private static FieldError describe(final String pointer, final String label, final Annotation constraint,
            final @Nullable Object invalidValue) {
        return switch (constraint) {
            case NotNull _ -> new FieldError(pointer, "required", label + " is required.");
            case NotBlank _ -> new FieldError(pointer, "required", label + " is required.");
            case NotEmpty _ -> new FieldError(pointer, "required", label + " is required.");
            case Size size -> describeSize(pointer, label, size, invalidValue);
            case Min min -> new FieldError(pointer, "out_of_range", label + " must be at least " + min.value() + ".");
            case Max max -> new FieldError(pointer, "out_of_range", label + " must be at most " + max.value() + ".");
            case DecimalMin min -> new FieldError(pointer, "out_of_range",
                    label + " must be at least " + min.value() + ".");
            case DecimalMax max -> new FieldError(pointer, "out_of_range",
                    label + " must be at most " + max.value() + ".");
            case Positive _ -> new FieldError(pointer, "out_of_range", label + " must be greater than 0.");
            case PositiveOrZero _ -> new FieldError(pointer, "out_of_range", label + " must not be negative.");
            case Negative _ -> new FieldError(pointer, "out_of_range", label + " must be less than 0.");
            case NegativeOrZero _ -> new FieldError(pointer, "out_of_range", label + " must not be positive.");
            case Pattern _ -> new FieldError(pointer, FieldError.INVALID_FORMAT, label + " has an invalid format.");
            case Email _ -> new FieldError(pointer, FieldError.INVALID_FORMAT, label + " has an invalid format.");
            default -> new FieldError(pointer, FieldError.INVALID_FORMAT, label + " is invalid.");
        };
    }

    private static FieldError describeSize(final String pointer, final String label, final Size size,
            final @Nullable Object invalidValue) {
        final boolean text = invalidValue instanceof CharSequence;
        final String unit = text ? " characters" : " items";
        final int length = switch (invalidValue) {
            case CharSequence chars -> chars.length();
            case Collection<?> collection -> collection.size();
            case Map<?, ?> map -> map.size();
            case Object[] array -> array.length;
            case null, default -> -1;
        };
        if (length > size.max()) {
            return new FieldError(pointer, "too_long", label + " must have at most " + size.max() + unit + ".");
        }
        final String code = text ? FieldError.INVALID_FORMAT : "out_of_range";
        return new FieldError(pointer, code, label + " must have at least " + size.min() + unit + ".");
    }

    /** The index of the element in its list or array, its key in a map, or its position in a set. */
    private static String elementSegment(final Path.Node node, final @Nullable Object container,
            final ConstraintViolation<?> violation) {
        if (node.getIndex() != null) {
            return node.getIndex().toString();
        }
        if (node.getKey() != null) {
            return escape(node.getKey().toString());
        }
        if (container instanceof Set<?> set) {
            // A JSON array read into an ordered set: the position is the array index.
            final Object element = node.getKind() == ElementKind.CONTAINER_ELEMENT
                    ? violation.getInvalidValue() : violation.getLeafBean();
            int index = 0;
            for (final Object candidate : set) {
                if (Objects.equals(candidate, element)) {
                    return Integer.toString(index);
                }
                index++;
            }
        }
        return "-";
    }

    private static @Nullable Object element(final @Nullable Object container, final Path.Node node,
            final String segment) {
        if (node.getKind() == ElementKind.CONTAINER_ELEMENT) {
            return null;
        }
        return switch (container) {
            case List<?> list when node.getIndex() != null && node.getIndex() < list.size() -> list.get(node.getIndex());
            case Map<?, ?> map when node.getKey() != null -> map.get(node.getKey());
            case Set<?> set when segment.chars().allMatch(Character::isDigit) && !segment.isEmpty() ->
                    set.stream().skip(Long.parseLong(segment)).findFirst().orElse(null);
            case List<?> _ -> null;
            case Map<?, ?> _ -> null;
            case Set<?> _ -> null;
            case null -> null;
            // Hibernate Validator gives the property of an iterable the element it cascaded into, not the iterable.
            default -> container;
        };
    }

    /** The value of a property node, from Hibernate Validator's node; {@code null} if it does not tell. */
    private static @Nullable Object propertyValue(final Path.Node node) {
        if (node instanceof org.hibernate.validator.path.PropertyNode property) {
            return property.getValue();
        }
        return null;
    }

    /** The name of a Java property in JSON: its {@code @JsonProperty} name, as in the generated models. */
    static String jsonName(final Class<?> type, final String property) {
        final Field field = ReflectionUtils.findField(type, property);
        if (field != null) {
            final JsonProperty annotation = field.getAnnotation(JsonProperty.class);
            if (annotation != null && !annotation.value().isEmpty()) {
                return annotation.value();
            }
        }
        final Method accessor = ReflectionUtils.findMethod(type, property);
        if (accessor != null) {
            final JsonProperty annotation = accessor.getAnnotation(JsonProperty.class);
            if (annotation != null && !annotation.value().isEmpty()) {
                return annotation.value();
            }
        }
        return property;
    }

    /** Escapes a JSON Pointer reference token (RFC 6901). */
    private static String escape(final String token) {
        return token.replace("~", "~0").replace("/", "~1");
    }

    private static List<Path.Node> nodes(final Path path) {
        final List<Path.Node> nodes = new ArrayList<>();
        path.forEach(nodes::add);
        return nodes;
    }

    private static List<FieldError> sorted(final List<FieldError> errors) {
        return errors.stream()
                .sorted(Comparator.comparing(FieldError::pointer).thenComparing(FieldError::code))
                .distinct()
                .limit(MAX_ERRORS)
                .toList();
    }

    /**
     * Where a parameter is in the request.
     *
     * @param prefix its pointer, or empty for the body
     * @param name its name for the detail
     */
    private record Location(String prefix, String name) {

        /** The request body: its members' pointers start at the root. */
        static final Location BODY = new Location("", "The request body");

        static Location of(final MethodParameter parameter) {
            final RequestHeader header = parameter.getParameterAnnotation(RequestHeader.class);
            if (header != null) {
                final String name = annotatedName(header.name(), header.value(), parameter);
                return new Location("#/header/" + escape(name), name);
            }
            final RequestParam query = parameter.getParameterAnnotation(RequestParam.class);
            if (query != null) {
                final String name = annotatedName(query.name(), query.value(), parameter);
                return new Location("#/query/" + escape(name), name);
            }
            final PathVariable path = parameter.getParameterAnnotation(PathVariable.class);
            if (path != null) {
                final String name = annotatedName(path.name(), path.value(), parameter);
                return new Location("#/path/" + escape(name), name);
            }
            if (parameter.hasParameterAnnotation(RequestBody.class)) {
                return BODY;
            }
            final String name = Objects.requireNonNullElse(parameter.getParameterName(), "parameter");
            return new Location("#/query/" + escape(name), name);
        }

        private static String annotatedName(final String name, final String value, final MethodParameter parameter) {
            if (!name.isEmpty()) {
                return name;
            }
            if (!value.isEmpty()) {
                return value;
            }
            return Objects.requireNonNullElse(parameter.getParameterName(), "parameter");
        }
    }
}
