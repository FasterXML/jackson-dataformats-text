package tools.jackson.dataformat.javaprop.util;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.dataformat.javaprop.JavaPropsSchema;

/**
 * Helper class used for splitting a flattened property key into
 * nested/structured path that can be used to traverse and/or define
 * hierarchic structure.
 */
public abstract class JPropPathSplitter
{
    protected final boolean _useSimpleIndex;

    protected JPropPathSplitter(boolean useSimpleIndex) {
        _useSimpleIndex = useSimpleIndex;
    }

    public static JPropPathSplitter create(JavaPropsSchema schema)
    {
        // will never be null
        String sep = schema.pathSeparator();
        final Markers indexMarker = schema.indexMarker();

        final JPropPathSplitter splitter;

        if (indexMarker == null) { // no index marker: only path separator, if anything
            splitter = pathOnlySplitter(schema);
        } else if (sep.isEmpty()) { // index marker but no path separator
            splitter = new IndexOnlySplitter(schema.parseSimpleIndexes(), indexMarker);
        } else { // both
            splitter = new FullSplitter(sep, schema.parseSimpleIndexes(),
                    indexMarker,
                    pathOnlySplitter(schema),
                    null, // prefix handled by `PrefixSkippingSplitter`
                    schema.pathSeparatorEscapeChar());
        }
        // [dataformats-text#100]: optional prefix to limit entries to bind
        return PrefixSkippingSplitter.construct(splitter, schema.prefix(), sep);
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
     * 
     * @return Newly added node; or {@code null} if entry was skipped (key
     *    does not start with {@link JavaPropsSchema#prefix()})
     */
    public abstract JPropNode splitAndAdd(JPropNode parent,
            String key, String value);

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
     * Decorator that implements optional {@link JavaPropsSchema#prefix()}:
     * entries with a key that does not start with the prefix are skipped, and
     * the prefix is removed from the key before the actual splitter sees it.
     * Used for all splitter types, since prefix is independent of path
     * separator and index marker settings.
     *
     * @since 3.4
     */
    public static class PrefixSkippingSplitter extends JPropPathSplitter
    {
        protected final JPropPathSplitter _splitter;

        /**
         * Prefix to strip, including trailing path separator (if any).
         */
        protected final String _prefix;

        protected PrefixSkippingSplitter(JPropPathSplitter splitter, String prefix) {
            super(false);
            _splitter = splitter;
            _prefix = prefix;
        }

        /**
         * @return Given splitter as-is if there is no prefix to strip; otherwise
         *    splitter decorated to strip the prefix
         */
        public static JPropPathSplitter construct(JPropPathSplitter splitter,
                String prefix, String pathSeparator)
        {
            if (prefix == null || prefix.isEmpty()) {
                return splitter;
            }
            return new PrefixSkippingSplitter(splitter, prefix + pathSeparator);
        }

        @Override
        public JPropNode splitAndAdd(JPropNode parent,
                String key, String value)
        {
            if (!key.startsWith(_prefix)) {
                return null;
            }
            return _splitter.splitAndAdd(parent, key.substring(_prefix.length()), value);
        }
    }

    /**
     * "No-op" implementation that does no splitting and simply adds entries
     * as is.
     */
    public static class NonSplitting extends JPropPathSplitter
    {
        public final static NonSplitting instance = new NonSplitting();

        private NonSplitting() { super(false); }
        
        @Override
        public JPropNode splitAndAdd(JPropNode parent,
                String key, String value)
        {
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
        public JPropNode splitAndAdd(JPropNode parent,
                String key, String value)
        {
            JPropNode curr = parent;
            int start = 0;
            final int keyLen = key.length();
            int ix;

            while ((ix = key.indexOf(_pathSeparatorChar, start)) >= start) {
                if (ix > start) { // segment before separator
                    if (key.charAt(ix - 1) == _pathSeparatorEscapeChar) { //potentially escaped, so process slowly
                      return _continueWithEscapes(curr, key, start, value);
                    }
                    String segment = key.substring(start, ix);
                    curr = _addSegment(curr, segment);
                }
                start = ix + 1;
                if (start == keyLen) {
                    break;
                }
            }
            return _lastSegment(curr, key, start, keyLen).setValue(value);
        }
        
        // Working character by character to handle escapes is slower 
        // than using indexOf, so only do it if we have an escape char 
        // before the path separator char.
        // Note that this resets back to the previous start, so one segment 
        // is scanned twice.
        private JPropNode _continueWithEscapes(JPropNode parent, String key, int start, String value) {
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
                        curr = _addSegment(curr, segment.toString());
                        segment = new StringBuilder();
                        start = ix + 1;
                    }
                } else {
                    escCount = 0;
                }             
            }
            segment.append(key, start, keylen);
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
        public JPropNode splitAndAdd(JPropNode parent,
                String key, String value)
        {
            JPropNode curr = parent;
            int start = 0;
            final int keyLen = key.length();
            int ix;

            while ((ix = key.indexOf(_pathSeparator, start)) >= start) {
                if (ix > start) { // segment before separator
                    String segment = key.substring(start, ix);
                    curr = _addSegment(curr, segment);
                }
                start = ix + _pathSeparatorLength;
                if (start == key.length()) {
                    break;
                }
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
                    Pattern.quote(_startMarker),
                    Pattern.quote(_endMarker)));
        }

        @Override
        public JPropNode splitAndAdd(JPropNode parent,
                String key, String value)
        {
            Matcher m = _indexMatch.matcher(key);
            // short-cut for common case of no index:
            if (!m.matches()) {
                return _addSegment(parent, key).setValue(value);
            }
            // otherwise we need to "peel" away layers
            return _splitMore(parent, m.group(1), m.group(2))
                    .setValue(value);
        }

        protected JPropNode _splitMore(JPropNode parent, String prefix, String indexStr)
        {
            // Last index first. Avoids recursion, as well as use of (backtracking) regexp
            // for each layer, as there may be many layers
            final Deque<Integer> indexes = new ArrayDeque<>();
            indexes.push(Integer.parseInt(indexStr));
            int end = prefix.length();
            int digitsEnd;
            while (prefix.startsWith(_endMarker, digitsEnd = end - _endMarker.length())) {
                // must have at least one digit between markers
                final int start = prefix.lastIndexOf(_startMarker,
                        digitsEnd - 1 - _startMarker.length());
                if (start < 0) {
                    break;
                }
                final int index = _asInt(prefix.substring(start + _startMarker.length(), digitsEnd));
                if (index < 0) { // not a (valid) index
                    break;
                }
                indexes.push(index);
                end = start;
            }
            if (end > 0) {
                parent = _addSegment(parent, prefix.substring(0, end));
            } // else nothing before index marker(s): first index applies to parent itself
              // (root-level array), same as with `FullSplitter`
            for (Integer index : indexes) {
                parent = parent.addByIndex(index);
            }
            return parent;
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
         * Prefix to strip, including trailing path separator; or {@code null}
         * if none.
         *<p>
         * NOTE: since 3.4 always {@code null} for instances created via
         * {@link JPropPathSplitter#create}, as prefix is handled by
         * {@link PrefixSkippingSplitter} for all splitter types: retained
         * for callers that pass prefix directly to constructor.
         */
        protected final String _prefix;

        /**
         * Escape character for path separators, or {@code '\0'} if escaping
         * is not in use.
         *
         * @since 3.4
         */
        protected final char _pathSeparatorEscapeChar;

        public FullSplitter(String pathSeparator, boolean useSimpleIndex,
                Markers indexMarker, JPropPathSplitter fallbackSplitter,
                String prefix)
        {
            this(pathSeparator, useSimpleIndex, indexMarker, fallbackSplitter,
                    prefix, '\0');
        }

        /**
         * @param pathSeparatorEscapeChar Character that escapes path separator
         *    (see {@link JavaPropsSchema#pathSeparatorEscapeChar()}), or
         *    {@code '\0'} for none; only used with single-character separator
         *
         * @since 3.4
         */
        public FullSplitter(String pathSeparator, boolean useSimpleIndex,
                Markers indexMarker, JPropPathSplitter fallbackSplitter,
                String prefix, char pathSeparatorEscapeChar)
        {
            super(useSimpleIndex);
            // [dataformats-text#798]: as with path-only splitters, escaping is only
            // supported for single-character separators
            _pathSeparatorEscapeChar = (pathSeparator.length() == 1)
                    ? pathSeparatorEscapeChar : '\0';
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
        public JPropNode splitAndAdd(JPropNode parent,
                String key, String value)
        {
            // [dataformats-text#100]: handle possible prefix
            if (_prefix != null) {
                if (!key.startsWith(_prefix)) {
                    return null;
                }
                key = key.substring(_prefix.length());
            }
            if (key.indexOf(_indexFirstChar) < 0) { // no index start marker
                return _simpleSplitter.splitAndAdd(parent, key, value);
            }
            Matcher m = _indexMatch.matcher(key);
            int start = 0;
            // [dataformats-text#798]: start of current segment, if it contains
            // escaped path separator(s); rest is then `key` from `start`
            StringBuilder escaped = null;

            while (m.find()) {
                // which match did we get? Either path separator (1), or index (2)
                int ix = m.start(1);

                if (ix >= 0) { // path separator...
                    // [dataformats-text#798]: ...possibly escaped; escape chars handled
                    // as with `CharPathOnlySplitter` (but empty segments always skipped)
                    int escStart = ix;
                    if (_pathSeparatorEscapeChar != 0) {
                        while ((escStart > start)
                                && (key.charAt(escStart - 1) == _pathSeparatorEscapeChar)) {
                            --escStart;
                        }
                    }
                    final int escCount = ix - escStart;
                    // half of escape chars (rounded up) are dropped
                    final int end = ix - ((escCount + 1) >> 1);
                    if ((escCount & 1) == 0) { // none, or even (escape each other): segment ends
                        parent = _addSegment(parent, escaped, key, start, end);
                        escaped = null;
                    } else { // odd: separator is part of name
                        if (escaped == null) {
                            escaped = new StringBuilder();
                        }
                        escaped.append(key, start, end).append(key, ix, m.end(1));
                    }
                    start = m.end(1);
                    continue;
                }
                // no, index marker, with contents
                parent = _addSegment(parent, escaped, key, start, m.start(2));
                escaped = null;
                start = m.end(2);
                ix = Integer.parseInt(m.group(3));
                parent = parent.addByIndex(ix);
            }
            return _addSegment(parent, escaped, key, start, key.length()).setValue(value);
        }

        /**
         * Helper method for adding segment that consists of {@code escaped}
         * (if not {@code null}) followed by {@code key} from {@code start}
         * to {@code end}; nothing is added for an empty segment.
         *
         * @since 3.4
         */
        private JPropNode _addSegment(JPropNode parent, StringBuilder escaped,
                String key, int start, int end)
        {
            if (escaped != null) {
                return _addSegment(parent, escaped.append(key, start, end).toString());
            }
            if (start < end) {
                return _addSegment(parent, key.substring(start, end));
            }
            return parent;
        }
    }
}
