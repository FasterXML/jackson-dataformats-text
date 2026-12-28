package com.fasterxml.jackson.dataformat.javaprop.util;

import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Properties;

import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.exc.StreamConstraintsException;

import com.fasterxml.jackson.dataformat.javaprop.JavaPropsSchema;

public class JPropNodeBuilder
{
    /**
     * @deprecated Since 2.10 use {@link #build(Map, JavaPropsSchema, StreamReadConstraints)}
     *    instead
     */
    @Deprecated // since 2.10
    public static JPropNode build(JavaPropsSchema schema,
            Properties props)
    {
        return build(props, schema);

    }

    /**
     * Variant that uses {@link StreamReadConstraints#defaults()}; and since it cannot
     * throw {@link StreamConstraintsException}, wraps it in {@link UncheckedIOException}
     * if maximum nesting depth is exceeded.
     *
     * @deprecated Since 2.21.11 use {@link #build(Map, JavaPropsSchema, StreamReadConstraints)}
     *    instead
     */
    @Deprecated // since 2.21.11
    public static JPropNode build(Map<?,?> content, JavaPropsSchema schema) 
    {
        try {
            return build(content, schema, StreamReadConstraints.defaults());
        } catch (StreamConstraintsException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Variant that enforces {@link StreamReadConstraints#getMaxNestingDepth()} while
     * nodes are being added, so that no nodes are created past the maximum depth.
     *
     * @since 2.21.11
     */
    public static JPropNode build(Map<?,?> content, JavaPropsSchema schema,
            StreamReadConstraints constraints)
        throws StreamConstraintsException
    {
        // Root value is the first level, and leaf nodes are scalars: so maximum depth
        // is the same as the maximum number of path segments
        final int maxDepth = constraints.getMaxNestingDepth();
        final JPropNode root = new JPropNode(maxDepth);
        try {
            JPropPathSplitter splitter = schema.pathSplitter();
            for (Map.Entry<?,?> entry : content.entrySet()) {
                // these should be Strings; but due to possible "compromised" properties,
                // let's play safe, coerce if and as necessary
                String key = String.valueOf(entry.getKey());
                String value = String.valueOf(entry.getValue());

                splitter.splitAndAdd(root, key, value);
            }
            return root;
        } catch (UncheckedIOException e) { // from `JPropNode`, for exceeding maximum depth
            // to get the standard exception
            constraints.validateNestingDepth(maxDepth + 1);
            throw e; // should never get here
        }
    }
}
