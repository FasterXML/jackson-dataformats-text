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
        // Root value is the first level, and leaf nodes are scalars: so maximum depth
        // is the same as the maximum number of path segments
        final int maxDepth = constraints.getMaxNestingDepth();
        final JPropNode root = new JPropNode(maxDepth);
        final JPropPathSplitter splitter = schema.pathSplitter();
        for (Map.Entry<?,?> entry : content.entrySet()) {
            // these should be Strings; but due to possible "compromised" properties,
            // let's play safe, coerce if and as necessary
            String key = String.valueOf(entry.getKey());
            String value = String.valueOf(entry.getValue());

            try {
                splitter.splitAndAdd(root, key, value);
            } catch (StreamConstraintsException e) { // from `JPropNode`, for exceeding maximum depth
                // to get the standard exception
                constraints.validateNestingDepth(maxDepth + 1);
                throw e; // should never get here
            }
        }
        return root;
    }
}
