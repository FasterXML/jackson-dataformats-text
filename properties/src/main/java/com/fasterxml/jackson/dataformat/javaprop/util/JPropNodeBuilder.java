package com.fasterxml.jackson.dataformat.javaprop.util;

import java.util.Map;
import java.util.Properties;

import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.exc.StreamConstraintsException;

import com.fasterxml.jackson.dataformat.javaprop.JavaPropsSchema;

public class JPropNodeBuilder
{
    /**
     * @deprecated Since 2.10
     */
    @Deprecated // since 2.10
    public static JPropNode build(JavaPropsSchema schema,
            Properties props)
    {
        return build(props, schema);

    }

    /**
     * Variant that does not limit nesting depth: should not be used for
     * content from untrusted sources.
     */
    public static JPropNode build(Map<?,?> content, JavaPropsSchema schema) 
    {
        JPropNode root = new JPropNode();
        JPropPathSplitter splitter = schema.pathSplitter();
        for (Map.Entry<?,?> entry : content.entrySet()) {
            // these should be Strings; but due to possible "compromised" properties,
            // let's play safe, coerce if and as necessary
            String key = String.valueOf(entry.getKey());
            String value = String.valueOf(entry.getValue());

            splitter.splitAndAdd(root, key, value);
        }
        return root;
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
        JPropNode root = new JPropNode();
        JPropPathSplitter splitter = schema.pathSplitter();
        for (Map.Entry<?,?> entry : content.entrySet()) {
            // as above, coerce if and as necessary
            splitter.splitAndAdd(root, String.valueOf(entry.getKey()),
                    String.valueOf(entry.getValue()), constraints);
        }
        return root;
    }
}
