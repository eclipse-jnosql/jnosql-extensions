/*
 * Copyright (c) 2026 Contributors to the Eclipse Foundation
 *
 *  All rights reserved. This program and the accompanying materials
 *  are made available under the terms of the Eclipse Public License 2.0
 *  and Apache License v2.0 which accompanies this distribution.
 *  The Eclipse Public License is available at https://www.eclipse.org/legal/epl-2.0
 *  and the Apache License v2.0 is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 *  You may elect to redistribute this code under either of these licenses.
 *
 *  Contributors:
 *
 *  Otavio Santana
 */
package org.eclipse.jnosql.jakartapersistence.mapping;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.eclipse.jnosql.communication.ReferenceToken;
import org.eclipse.jnosql.communication.function.ArgumentType;
import org.eclipse.jnosql.communication.function.FunctionArgument;
import org.eclipse.jnosql.communication.function.FunctionSignature;
import org.eclipse.jnosql.communication.function.NativeFunction;
import org.eclipse.jnosql.communication.function.ScalarOperation;
import org.eclipse.jnosql.communication.function.StandardFunction;
import org.eclipse.jnosql.communication.semistructured.CriteriaOperand;

import java.math.BigInteger;
import java.util.List;

/**
 * Translates the structured operands of a native function predicate into Jakarta Persistence Criteria
 * {@link Expression expressions}.
 *
 * <p>Persistent attribute references are resolved by the same attribute naming rules as ordinary predicates, evaluable
 * arguments are consumed as the values already produced by the JNoSQL core, and native functions are mapped to
 * portable {@link CriteriaBuilder} operations. A function that cannot be translated is rejected with an
 * {@link UnsupportedOperationException}; it is never ignored, flattened into an attribute name or evaluated in Java.</p>
 */
@SuppressWarnings("unchecked")
final class NativeExpressionConverter {

    static final NativeExpressionConverter INSTANCE = new NativeExpressionConverter();

    private NativeExpressionConverter() {
    }

    Expression<?> operand(CriteriaOperand operand, CriteriaBuilder cb, Root<?> root) {
        if (operand instanceof CriteriaOperand.Attribute attribute) {
            return attribute(attribute.name(), root);
        } else if (operand instanceof CriteriaOperand.Function function) {
            return function(function.function(), cb, root);
        }
        Object value = ((CriteriaOperand.Constant) operand).value().get();
        Expression<?> expression = expressionOf(value, cb, root);
        return expression != null ? expression : cb.literal(value);
    }

    /**
     * Converts a comparison value that is not a plain literal: a {@link ReferenceToken} becomes the referenced
     * attribute path and a {@link NativeFunction} its Criteria expression.
     *
     * @return the expression, or {@code null} when the value is an ordinary value
     */
    Expression<?> expressionOf(Object value, CriteriaBuilder cb, Root<?> root) {
        if (value instanceof ReferenceToken token) {
            return attribute(token.value(), root);
        }
        if (value instanceof NativeFunction function) {
            return function(function, cb, root);
        }
        return null;
    }

    Expression<?> function(NativeFunction function, CriteriaBuilder cb, Root<?> root) {
        var standard = StandardFunction.find(function.name());
        if (standard.isEmpty()) {
            return scalar(function, cb, root);
        }
        return standard(standard.get(), function.arguments(), cb, root);
    }

    private Expression<?> standard(StandardFunction standard, List<FunctionArgument> arguments,
                                   CriteriaBuilder cb, Root<?> root) {
        return switch (standard) {
            case ABS -> cb.abs((Expression<Number>) argument(standard, arguments, 0, cb, root));
            case LENGTH -> cb.length(text(standard, arguments, 0, cb, root));
            case LOWER -> cb.lower(text(standard, arguments, 0, cb, root));
            case UPPER -> cb.upper(text(standard, arguments, 0, cb, root));
            case LEFT -> left(standard, arguments, cb, root);
            case RIGHT -> right(standard, arguments, cb, root);
        };
    }

    private Expression<?> scalar(NativeFunction function, CriteriaBuilder cb, Root<?> root) {
        ScalarOperation operation = ScalarOperation.find(function.name()).orElseThrow(() ->
                new UnsupportedOperationException("The native function " + function.name()
                        + " is not supported by the Jakarta Persistence extension"));
        List<FunctionArgument> arguments = function.arguments();
        return switch (operation) {
            case ADD -> cb.sum(number(operation, arguments, 0, cb, root), number(operation, arguments, 1, cb, root));
            case SUBTRACT -> cb.diff(number(operation, arguments, 0, cb, root),
                    number(operation, arguments, 1, cb, root));
            case MULTIPLY -> cb.prod(number(operation, arguments, 0, cb, root),
                    number(operation, arguments, 1, cb, root));
            case DIVIDE -> cb.quot(number(operation, arguments, 0, cb, root),
                    number(operation, arguments, 1, cb, root));
            case NEGATE -> cb.neg(number(operation, arguments, 0, cb, root));
            // the operand is validated as numeric and returned unchanged
            case POSITIVE -> number(operation, arguments, 0, cb, root);
            case CONCAT -> cb.concat(text(operation, arguments, 0, cb, root), text(operation, arguments, 1, cb, root));
            case LIKE -> like(operation, arguments, cb, root);
        };
    }

    private Expression<Number> number(FunctionSignature function, List<FunctionArgument> arguments, int index,
                                      CriteriaBuilder cb, Root<?> root) {
        return (Expression<Number>) argument(function, arguments, index, cb, root);
    }

    /*
     * value LIKE pattern ESCAPE escape. The escape is a single character that is not a wildcard. It is
     * translated with the CriteriaBuilder overloads that carry the escape, so the database matches the pattern.
     */
    private Predicate like(ScalarOperation function, List<FunctionArgument> arguments,
                           CriteriaBuilder cb, Root<?> root) {
        Expression<String> value = text(function, arguments, 0, cb, root);
        Expression<String> pattern = text(function, arguments, 1, cb, root);
        FunctionArgument escape = arguments.get(2);
        if (!isEvaluable(escape)) {
            throw new UnsupportedOperationException("The LIKE escape must not depend on stored attributes");
        }
        Object character = evaluated(escape, function, 2);
        if (character == null) {
            return cb.like(value, pattern, cb.nullLiteral(Character.class));
        }
        if (!ArgumentType.STRING.accepts(character)) {
            throw new IllegalArgumentException("Invalid argument type for " + function.name()
                    + " at position 3: expected " + ArgumentType.STRING + " but found "
                    + character.getClass().getName());
        }
        return cb.like(value, pattern, escapeCharacter((String) character));
    }

    private static char escapeCharacter(String escape) {
        if (escape.codePointCount(0, escape.length()) != 1) {
            throw new IllegalArgumentException("The LIKE escape must be a single character but was '" + escape + "'");
        }
        if ("_".equals(escape) || "%".equals(escape)) {
            throw new IllegalArgumentException("The LIKE escape must not be a wildcard: '" + escape + "'");
        }
        if (escape.length() != 1) {
            throw new UnsupportedOperationException("The LIKE escape '" + escape
                    + "' is a supplementary character, which Jakarta Persistence cannot represent");
        }
        return escape.charAt(0);
    }

    private Expression<String> left(StandardFunction function, List<FunctionArgument> arguments,
                                    CriteriaBuilder cb, Root<?> root) {
        Expression<String> text = text(function, arguments, 0, cb, root);
        Expression<Integer> length = length(function, arguments, 1, cb, root);
        if (!isEvaluable(arguments.get(1))) {
            // Some databases (Derby) reject a SUBSTR length computed from data that exceeds the text length
            length = cb.<Integer>selectCase()
                    .when(cb.gt(length, cb.length(text)), cb.length(text))
                    .otherwise(length);
        }
        return cb.substring(text, cb.literal(1), length);
    }

    /*
     * RIGHT(text, n) is substring(text, max(1, length(text) - n + 1)). The start is never below the one-based
     * first position, so a length beyond the text returns the whole text and a zero length starts after the end.
     */
    private Expression<String> right(StandardFunction function, List<FunctionArgument> arguments,
                                     CriteriaBuilder cb, Root<?> root) {
        Expression<String> text = text(function, arguments, 0, cb, root);
        Expression<Integer> length = length(function, arguments, 1, cb, root);
        Expression<Integer> start = cb.sum(cb.diff(cb.length(text), length), 1);
        Expression<Integer> bounded = cb.<Integer>selectCase()
                .when(cb.lt(start, 1), 1)
                .otherwise(start);
        return cb.substring(text, bounded);
    }

    private Expression<String> text(FunctionSignature function, List<FunctionArgument> arguments, int index,
                                    CriteriaBuilder cb, Root<?> root) {
        return (Expression<String>) argument(function, arguments, index, cb, root);
    }

    private Expression<Integer> length(StandardFunction function, List<FunctionArgument> arguments, int index,
                                       CriteriaBuilder cb, Root<?> root) {
        FunctionArgument argument = arguments.get(index);
        if (isEvaluable(argument)) {
            Object value = evaluated(argument, function, index);
            if (value == null) {
                return cb.nullLiteral(Integer.class);
            }
            return cb.literal(length(function, index, value));
        }
        Expression<?> expression = argument(function, arguments, index, cb, root);
        if (Integer.class.equals(boxed(expression.getJavaType()))) {
            return (Expression<Integer>) expression;
        }
        return expression.cast(Integer.class);
    }

    private Expression<?> argument(FunctionSignature function, List<FunctionArgument> arguments, int index,
                                   CriteriaBuilder cb, Root<?> root) {
        ArgumentType type = function.parameters().get(index);
        FunctionArgument argument = arguments.get(index);
        if (argument instanceof FunctionArgument.AttributePath path) {
            Expression<?> attribute = attribute(path.path(), root);
            requireType(function, index, type, attribute);
            return attribute;
        } else if (argument instanceof FunctionArgument.NativeArgument nested) {
            return function(nested.function(), cb, root);
        }
        return literal(function, index, type, evaluated(argument, function, index), cb);
    }

    private Expression<?> attribute(String name, Root<?> root) {
        Path<?> path = root.get(BaseQueryParser.getFieldName(name));
        if (path == null) {
            throw new UnsupportedOperationException("The attribute " + name
                    + " cannot be used as a native function argument");
        }
        return path;
    }

    private Expression<?> literal(FunctionSignature function, int index, ArgumentType type, Object value,
                                  CriteriaBuilder cb) {
        if (value == null) {
            Class<?> nullType = switch (type) {
                case STRING -> String.class;
                case INTEGER -> Integer.class;
                case NUMERIC -> Number.class;
            };
            return cb.nullLiteral(nullType);
        }
        if (!type.accepts(value)) {
            throw new IllegalArgumentException("Invalid argument type for " + function.name() + " at position "
                    + (index + 1) + ": expected " + type + " but found " + value.getClass().getName());
        }
        return cb.literal(value);
    }

    private static boolean isEvaluable(FunctionArgument argument) {
        return !(argument instanceof FunctionArgument.AttributePath)
                && !(argument instanceof FunctionArgument.NativeArgument);
    }

    private static Object evaluated(FunctionArgument argument, FunctionSignature function, int index) {
        if (argument instanceof FunctionArgument.Literal literal) {
            return literal.value();
        } else if (argument instanceof FunctionArgument.ValueArgument value) {
            return value.value().get();
        } else if (argument instanceof FunctionArgument.EvaluableArgument nested) {
            return nested.function().get();
        } else if (argument instanceof FunctionArgument.NamedParameter parameter) {
            throw new IllegalStateException("Unbound parameter :" + parameter.name() + " in " + function.name()
                    + " at position " + (index + 1));
        } else if (argument instanceof FunctionArgument.PositionalParameter parameter) {
            throw new IllegalStateException("Unbound parameter ?" + parameter.position() + " in " + function.name()
                    + " at position " + (index + 1));
        }
        throw new UnsupportedOperationException("The argument " + argument + " of "
                + function.name() + " cannot be evaluated independently of the database");
    }

    // mirrors the core contract: negative lengths are invalid and lengths beyond the int range are clamped
    private static int length(StandardFunction function, int index, Object value) {
        if (!ArgumentType.INTEGER.accepts(value)) {
            throw new IllegalArgumentException("Invalid argument type for " + function.name() + " at position "
                    + (index + 1) + ": expected " + ArgumentType.INTEGER + " but found "
                    + value.getClass().getName());
        }
        if (value instanceof BigInteger big) {
            if (big.signum() < 0) {
                throw negative(function, index, value);
            }
            return big.bitLength() > 31 ? Integer.MAX_VALUE : big.intValue();
        }
        long number = ((Number) value).longValue();
        if (number < 0) {
            throw negative(function, index, value);
        }
        return number > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) number;
    }

    private static IllegalArgumentException negative(StandardFunction function, int index, Object value) {
        return new IllegalArgumentException("Invalid argument value for " + function.name() + " at position "
                + (index + 1) + ": the length must not be negative but was " + value);
    }

    private static void requireType(FunctionSignature function, int index, ArgumentType type, Expression<?> attribute) {
        Class<?> javaType = boxed(attribute.getJavaType());
        boolean compatible = javaType != null && switch (type) {
            case STRING -> String.class.equals(javaType);
            case INTEGER -> javaType == Byte.class || javaType == Short.class || javaType == Integer.class
                    || javaType == Long.class || javaType == BigInteger.class;
            case NUMERIC -> Number.class.isAssignableFrom(javaType);
        };
        if (!compatible) {
            throw new UnsupportedOperationException("The attribute type " + attribute.getJavaType()
                    + " is not supported by " + function.name() + " at position " + (index + 1)
                    + ": expected " + type);
        }
    }

    static Class<?> boxed(Class<?> type) {
        if (type == null || !type.isPrimitive()) {
            return type;
        }
        return switch (type.getName()) {
            case "int" -> Integer.class;
            case "long" -> Long.class;
            case "short" -> Short.class;
            case "byte" -> Byte.class;
            case "double" -> Double.class;
            case "float" -> Float.class;
            case "boolean" -> Boolean.class;
            case "char" -> Character.class;
            default -> type;
        };
    }
}
