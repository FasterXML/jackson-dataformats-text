package com.fasterxml.jackson.dataformat.javaprop.util;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.exc.StreamConstraintsException;

import com.fasterxml.jackson.dataformat.javaprop.JavaPropsSchema;

/**
 * Helper class used for splitting a flattened property key into
 * nested/structured path that can be used to traverse and/or define
 * hierarchic structure.
 */
public abstract class JPropPathSplitter
{
    // Used when caller does not pass constraints
    private final static StreamReadConstraints UNLIMITED_DEPTH = StreamReadConstraints.builder()
            .maxNestingDepth(Integer.MAX_VALUE)
            .build();

    protected final boolean _useSimpleIndex;

    protected JPropPathSplitter(boolean useSimpleIndex) {
        _useSimpleIndex = useSimpleIndex;
    }

    public static JPropPathSplitter create(JavaPropsSchema schema)
    {
        // will never be null
        String sep = schema.pathSeparator();
        final Markers indexMarker = schema.indexMarker();

        // First: index marker in use?
        if (indexMarker == null) { // nope, only path separator, if anything
            // and if no separator, can use bogus "splitter":
            return pathOnlySplitter(schema);
        }
        // Yes, got index marker to use. But separator?
        if (sep.isEmpty()) {
            return new IndexOnlySplitter(schema.parseSimpleIndexes(), indexMarker);
        }
        return new FullSplitter(sep, schema.parseSimpleIndexes(),
                indexMarker,
                pathOnlySplitter(schema),
                schema.prefix());
    }

    private static JPropPathSplitter pathOnlySplitter(JavaPropsSchema schema)
    {
        String sep = schema.pathSeparator();
        if (sep.isEmpty()) {
            return NonSplitting.instance;
        }
        // otherwise it's still quite simple
        if (sep.length() == 1) {
            return new CharPathOnlySplitter(sep.charAt(0), schema.pathSeparatorEscapeChar(), schema.parseSimpleIndexes());
        }
        return new StringPathOnlySplitter(sep, schema.parseSimpleIndexes());
    }

    /**
     * Main access method for splitting key into one or more segments and using
     * segmentation to add the String value as a node in its proper location.
     *<p>
     * NOTE: does not limit nesting depth.
     * 
     * @return Newly added node
     */
    public JPropNode splitAndAdd(JPropNode parent,
            String key, String value)
    {
        try {
            return splitAndAdd(parent, key, value, UNLIMITED_DEPTH);
        } catch (StreamConstraintsException e) { // should never occur
            throw new IllegalStateException(e);
        }
    }

    /**
     * Variant that verifies that the maximum nesting depth is not exceeded, before
     * adding each segment. Since root node represents the root-level Object
     * (or Array), depth is the same as the number of segments.
     *<p>
     * NOTE: default implementation calls the variant without constraints, for
     * compatibility with custom sub-classes: sub-classes must override at least one
     * of the two.
     *
     * @return Newly added node
     *
     * @since 2.21.11
     */
    protected JPropNode splitAndAdd(JPropNode parent,
            String key, String value, StreamReadConstraints constraints)
        throws StreamConstraintsException
    {
        return splitAndAdd(parent, key, value);
    }

    /*
    /**********************************************************************
    /* Helper methods for implementations
    /**********************************************************************
     */

    protected JPropNode _addSegment(JPropNode parent, String segment)
    {
        if (_useSimpleIndex) {
            int ix = _asInt(segment);
            if (ix >= 0) {
                return parent.addByIndex(ix);
            }
        }
        return parent.addByName(segment);
    }

    protected JPropNode _lastSegment(JPropNode parent, String path, int start, int end)
    {
        if (start < end) {
            if (start > 0) {
                path = path.substring(start);
            }
            parent = _addSegment(parent, path);
        }
        return parent;
    }

    protected int _asInt(String segment) {
        final int len = segment.length();
        // do not allow ridiculously long numbers as indexes
        if ((len == 0) || (len > 9)) {
            return -1;
        }
        char c = segment.charAt(0);
        if ((c > '9') || (c < '0')) {
            return -1;
        }
        for (int i = 0; i < len; ++i) {
            c = segment.charAt(i);
            if ((c > '9') || (c < '0')) {
                return -1;
            }
        }
        return Integer.parseInt(segment);
    }

    /*
    /**********************************************************************
    /* Implementations
    /**********************************************************************
     */

    /**
     * "No-op" implementation that does no splitting and simply adds entries
     * as is.
     */
    public static class NonSplitting extends JPropPathSplitter
    {
        public final static NonSplitting instance = new NonSplitting();

        private NonSplitting() { super(false); }
        
        @Override
        protected JPropNode splitAndAdd(JPropNode parent,
                String key, String value, StreamReadConstraints constraints)
            throws StreamConstraintsException
        {
            constraints.validateNestingDepth(1);
            return parent.addByName(key).setValue(value);
        }
    }

    /**
     * Simple variant where we only have path separator, and optional "segment
     * is index iff value is integer number"
     */
    public static class CharPathOnlySplitter extends JPropPathSplitter
    {
        protected final char _pathSeparatorChar;
        protected final char _pathSeparatorEscapeChar;

        public CharPathOnlySplitter(char sepChar, char pathSeparatorEscapeChar, boolean useIndex)
        {
            super(useIndex);
            _pathSeparatorChar = sepChar;
            _pathSeparatorEscapeChar = pathSeparatorEscapeChar;
        }        

        @Override
        protected JPropNode splitAndAdd(JPropNode parent,
                String key, String value, StreamReadConstraints constraints)
            throws StreamConstraintsException
        {
            JPropNode curr = parent;
            int start = 0;
            int depth = 0;
            final int keyLen = key.length();
            int ix;

            while ((ix = key.indexOf(_pathSeparatorChar, start)) >= start) {
                if (ix > start) { // segment before separator
                    if (key.charAt(ix - 1) == _pathSeparatorEscapeChar) { //potentially escaped, so process slowly
                      return _continueWithEscapes(curr, key, start, value,
                              constraints, depth);
                    }
                    String segment = key.substring(start, ix);
                    constraints.validateNestingDepth(++depth);
                    curr = _addSegment(curr, segment);
                }
                start = ix + 1;
                if (start == keyLen) {
                    break;
                }
            }
            if (start < keyLen) {
                constraints.validateNestingDepth(++depth);
            }
            return _lastSegment(curr, key, start, keyLen).setValue(value);
        }
        
        // Working character by character to handle escapes is slower 
        // than using indexOf, so only do it if we have an escape char 
        // before the path separator char.
        // Note that this resets back to the previous start, so one segment 
        // is scanned twice.
        private JPropNode _continueWithEscapes(JPropNode parent, String key, int start, String value,
                StreamReadConstraints constraints, int depth)
            throws StreamConstraintsException
        {
            JPropNode curr = parent;
          
            int keylen = key.length();
            int escCount = 0;
            
            StringBuilder segment = new StringBuilder();
            
            for (int ix = start; ix < keylen; ++ix) {
                int cc = key.charAt(ix);
                if (cc ==_pathSeparatorEscapeChar) {
                    escCount++;  
                } else if (cc == _pathSeparatorChar) {
                    if (escCount > 0) {
                        segment.append(key, start, ix - ((escCount + 1) >> 1));
                        if (escCount % 2 == 0) {
                            constraints.validateNestingDepth(++depth);
                            curr = _addSegment(curr, segment.toString());
                            segment = new StringBuilder();
                            start = ix + 1;
                        } else {
                            segment.append((char) cc);
                            start = ix + 1;
                        }
                        escCount = 0;
                    } else {
                        segment.append(key, start, ix);
                        constraints.validateNestingDepth(++depth);
                        curr = _addSegment(curr, segment.toString());
                        segment = new StringBuilder();
                        start = ix + 1;
                    }
                } else {
                    escCount = 0;
                }             
            }
            segment.append(key, start, keylen);
            constraints.validateNestingDepth(++depth);
            curr = _addSegment(curr, segment.toString()).setValue(value);
            
            return curr;            
        }
    }

    /**
     * Simple variant where we only have path separator, and optional "segment
     * is index iff value is integer number"
     */
    public static class StringPathOnlySplitter extends JPropPathSplitter
    {
        protected final String _pathSeparator;
        protected final int _pathSeparatorLength;

        public StringPathOnlySplitter(String pathSeparator, boolean useIndex)
        {
            super(useIndex);
            _pathSeparator = pathSeparator;
            _pathSeparatorLength = pathSeparator.length();
        }

        @Override
        protected JPropNode splitAndAdd(JPropNode parent,
                String key, String value, StreamReadConstraints constraints)
            throws StreamConstraintsException
        {
            JPropNode curr = parent;
            int start = 0;
            int depth = 0;
            final int keyLen = key.length();
            int ix;

            while ((ix = key.indexOf(_pathSeparator, start)) >= start) {
                if (ix > start) { // segment before separator
                    String segment = key.substring(start, ix);
                    constraints.validateNestingDepth(++depth);
                    curr = _addSegment(curr, segment);
                }
                start = ix + _pathSeparatorLength;
                if (start == key.length()) {
                    break;
                }
            }
            if (start < keyLen) {
                constraints.validateNestingDepth(++depth);
            }
            return _lastSegment(curr, key, start, keyLen).setValue(value);
        }
    }
    
    /**
     * Special variant that does not use path separator, but does allow
     * index indicator, at the end of path.
     */
    public static class IndexOnlySplitter extends JPropPathSplitter
    {
        protected final Pattern _indexMatch;

        private final String _startMarker, _endMarker;

        public IndexOnlySplitter(boolean useSimpleIndex,
                Markers indexMarker)
        {
            super(useSimpleIndex);
            _startMarker = indexMarker.getStart();
            _endMarker = indexMarker.getEnd();
            _indexMatch = Pattern.compile(String.format("(.*)%s(\\d{1,9})%s$",
                    Pattern.quote(indexMarker.getStart()),
                    Pattern.quote(indexMarker.getEnd())));
        }

        @Override
        protected JPropNode splitAndAdd(JPropNode parent,
                String key, String value, StreamReadConstraints constraints)
            throws StreamConstraintsException
        {
            Matcher m = _indexMatch.matcher(key);
            // short-cut for common case of no index:
            if (!m.matches()) {
                constraints.validateNestingDepth(1);
                return _addSegment(parent, key).setValue(value);
            }
            // otherwise "peel" away index layers, last one first. Avoids recursion, as well as
            // use of (backtracking) regexp for each layer, as there may be many layers
            final Deque<Integer> indexes = new ArrayDeque<>();
            int end = m.end(1);
            indexes.push(Integer.parseInt(m.group(2)));
            // one level for name, one for the last index
            int depth = 2;
            constraints.validateNestingDepth(depth);

            int start;
            while ((start = _findIndexStart(key, end)) >= 0) {
                constraints.validateNestingDepth(++depth);
                indexes.push(Integer.parseInt(key.substring(start + _startMarker.length(),
                        end - _endMarker.length())));
                end = start;
            }
            parent = _addSegment(parent, key.substring(0, end));
            for (Integer index : indexes) {
                parent = parent.addByIndex(index);
            }
            return parent.setValue(value);
        }

        /**
         * Helper method that finds start of the index (including start marker) that
         * ends (including end marker) right before given offset.
         *
         * @return Offset of the start marker, if there is an index; -1 if not
         */
        private int _findIndexStart(String key, int end)
        {
            final int digitsEnd = end - _endMarker.length();
            if (!key.startsWith(_endMarker, digitsEnd)) {
                return -1;
            }
            // same limit for number of digits as with `_indexMatch`
            for (int ix = digitsEnd - 1, min = Math.max(0, digitsEnd - 9); ix >= min; --ix) {
                final char c = key.charAt(ix);
                if ((c > '9') || (c < '0')) {
                    return -1;
                }
                final int start = ix - _startMarker.length();
                if (key.startsWith(_startMarker, start)) {
                    return start;
                }
            }
            return -1;
        }
    }

    /**
     * Instance that supports both path separator and index markers
     * (and possibly also "simple" indexes)
     */
    public static class FullSplitter extends JPropPathSplitter
    {
        protected final Pattern _indexMatch;

        // small but important optimization for cases where index markers are absent
        protected final int _indexFirstChar;
        protected final JPropPathSplitter _simpleSplitter;

        /**
         * @since 2.10
         */
        protected final String _prefix;

        public FullSplitter(String pathSeparator, boolean useSimpleIndex,
                Markers indexMarker, JPropPathSplitter fallbackSplitter,
                String prefix)
        {
            super(useSimpleIndex);
            String startMarker = indexMarker.getStart();
            _indexFirstChar = startMarker.charAt(0);
            _simpleSplitter = fallbackSplitter;
            if (prefix == null || prefix.isEmpty()) {
                _prefix = null;
            } else {
                _prefix = prefix + pathSeparator;
            }
            _indexMatch = Pattern.compile(String.format
                    ("(%s)|(%s(\\d{1,9})%s)",
                            Pattern.quote(pathSeparator),
                            Pattern.quote(startMarker),
                            Pattern.quote(indexMarker.getEnd())));
        }

        @Override
        protected JPropNode splitAndAdd(JPropNode parent,
                String key, String value, StreamReadConstraints constraints)
            throws StreamConstraintsException
        {
            // [dataformats-text#100]: handle possible prefix
            if (_prefix != null) {
                if (!key.startsWith(_prefix)) {
                    return null;
                }
                key = key.substring(_prefix.length());
            }            
            if (key.indexOf(_indexFirstChar) < 0) { // no index start marker
                return _simpleSplitter.splitAndAdd(parent, key, value, constraints);
            }
            Matcher m = _indexMatch.matcher(key);
            int start = 0;
            int depth = 0;

            while (m.find()) {
                // which match did we get? Either path separator (1), or index (2)
                int ix = m.start(1);

                if (ix >= 0) { // path separator...
                    if (ix > start) {
                        String segment = key.substring(start, ix);
                        constraints.validateNestingDepth(++depth);
                        parent = _addSegment(parent, segment);
                    }
                    start = m.end(1);
                    continue;
                }
                // no, index marker, with contents
                ix = m.start(2);
                if (ix > start) {
                    String segment = key.substring(start, ix);
                    constraints.validateNestingDepth(++depth);
                    parent = _addSegment(parent, segment);
                }
                start = m.end(2);
                ix = Integer.parseInt(m.group(3));
                constraints.validateNestingDepth(++depth);
                parent = parent.addByIndex(ix);
            }
            if (start < key.length()) {
                constraints.validateNestingDepth(++depth);
            }
            return _lastSegment(parent, key, start, key.length()).setValue(value);
        }
    }
}
