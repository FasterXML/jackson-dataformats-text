package tools.jackson.dataformat.javaprop.util;

import java.util.Map;

import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.exc.StreamConstraintsException;

import tools.jackson.dataformat.javaprop.JavaPropsSchema;

public class JPropNodeBuilder
{
    /**
     * Variant that uses {@link StreamReadConstraints#defaults()}.
     *
     * @deprecated Since 3.1.11 use {@link #build(Map, JavaPropsSchema, StreamReadConstraints)}
     *    instead
     */
    @Deprecated // since 3.1.11
    public static JPropNode build(Map<?,?> content, JavaPropsSchema schema) 
    {
        return build(content, schema, StreamReadConstraints.defaults());
    }

    /**
     * Variant that enforces {@link StreamReadConstraints#getMaxNestingDepth()} while
     * nodes are being added, so that no nodes are created past the maximum depth.
     *
     * @since 3.1.11
     */
    public static JPropNode build(Map<?,?> content, JavaPropsSchema schema,
            StreamReadConstraints constraints)
        throws StreamConstraintsException
    {
        final JPropNode root = new JPropNode(constraints, 0);
        final JPropPathSplitter splitter = schema.pathSplitter();
        for (Map.Entry<?,?> entry : content.entrySet()) {
            // these should be Strings; but due to possible "compromised" properties,
            // let's play safe, coerce if and as necessary
            String key = String.valueOf(entry.getKey());
            String value = String.valueOf(entry.getValue());

            splitter.splitAndAdd(root, key, value);
        }
        return root;
    }
}
