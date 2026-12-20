
package tools.jackson.dataformat.csv;

import java.util.*;
import java.util.function.UnaryOperator;

import tools.jackson.core.FormatSchema;

/**
 * Simple {@link FormatSchema} sub-type that defines properties of
 * a CSV document to read or write.
 * Instances are thread-safe and immutable.
 * <p>
 * Properties supported currently are:
 *<ul>
 * <li>{@code columns} (List of {@link Column}) [default: empty List]: Ordered list of columns (which may be empty, see below).
 *   Each column has name (mandatory)  as well as type (optional; if not
 *   defined, defaults to "String").
 *   Note that
 *  </li>
 * <li>{@code useHeader} (boolean) [default: false]: whether the first line of physical document defines
 *    column names (true) or not (false): if enabled, parser will take
 *    first-line values to define column names; and generator will output
 *    column names as the first line
 *  </li>
 * <li>{@code quoteChar} (char) [default: double-quote ('")]: character used for quoting values
 *   that contain quote characters or linefeeds.
 *  </li>
 * <li>{@code columnSeparator} (String) [default: comma (",")]: character, or (since 3.4) sequence of
 *     characters, used to separate values.
 *     Other commonly used values include tab ("\t") and pipe ("|")
 *  </li>
 * <li>{@code arrayElementSeparator} (String) [default: semicolon (";")]: string used to separate array elements.
 *  </li>
 * <li>{@code lineSeparator} (String) [default: "\n"]: character used to separate data rows.
 *    Only used by generator; parser accepts three standard linefeeds ("\r", "\r\n", "\n").
 *  </li>
 * <li>{@code escapeChar} (int) [default: -1 meaning "none"]: character, if any, used to
 *   escape values. Most commonly defined as backslash ('\'). Only used by parser;
 *   generator only uses quoting, including doubling up of quotes to indicate quote char
 *   itself.
 *  </li>
 * <li>{@code skipFirstDataRow} (boolean) [default: false]: whether the first data line (either
 *    first line of the document, if useHeader=false, or second, if useHeader=true)
 *    should be completely ignored by parser. Needed to support CSV-like file formats
 *    that include additional non-data content before real data begins (specifically
 *    some database dumps do this)
 *  </li>
 * <li>{@code nullValue} (String) [default: "" (empty String)]: When asked to write Java `null`,
 *    this String value will be used instead.<br />
 *   Null values will also be recognized during value reads.
 *  </li>
 * <li>{@code strictHeaders} (boolean) [default: false] (added in Jackson 2.7): whether names of
 *   columns defined in the schema MUST match with actual declaration from
 *   the header row (if header row handling enabled): if true, they must be and
 *   an exception if thrown if order differs: if false, no verification is performed.
 *  </li>
 * <li>{@code allowComments} (boolean) [default: false]: whether lines that start with character "#"
 *  are processed as comment lines and skipped/ignored.
 *  </li>
 * <li>{@code anyProperty} (String) [default: none]: if "any properties" (properties for
 *   'extra' columns; ones not specified in schema) are enabled, they are mapped to
 *    this name: leaving it as {@code null} disables use of
 *   "any properties" (and they are either ignored, or an exception
 * is thrown, depending on other settings); setting it to a non-null
 * String value will expose all extra properties under one specified name.
 * Most often used with Jackson {@code @JsonAnySetter} annotation.
 *  </li>
 *</ul>
 *<p>
 * Note that schemas without any columns are legal, but if no columns
 * are added, behavior of parser/generator is usually different and
 * content will be exposed as logical Arrays instead of Objects.
 *<p>
 * There are 4 ways to create <code>CsvSchema</code> instances:
 *<ul>
 * <li>Manually build one, using {@link Builder}
 *  </li>
 * <li>Modify existing schema (using <code>withXxx</code> methods
 *    or {@link #rebuild} for creating {@link Builder})
 *  </li>
 * <li>Create schema based on a POJO definition (Class), using
 *    {@link CsvMapper} methods like {@link CsvMapper#schemaFor(java.lang.Class)}.
 *  </li>
 * <li>Request that {@link CsvParser} reads schema from the first line:
 *    enable "useHeader" property for the initial schema, and let parser
 *    read column names from the document itself.
 *  </li>
 *</ul>
 */
public class CsvSchema 
    implements FormatSchema,
        Iterable<CsvSchema.Column>,
        java.io.Serializable
{
    private static final long serialVersionUID = 3L;

    /*
    /**********************************************************************
    /* Constants, feature flags
    /**********************************************************************
     */

    protected final static int ENCODING_FEATURE_USE_HEADER = 0x0001;
    protected final static int ENCODING_FEATURE_SKIP_FIRST_DATA_ROW = 0x0002;
    protected final static int ENCODING_FEATURE_ALLOW_COMMENTS = 0x0004;
    protected final static int ENCODING_FEATURE_REORDER_COLUMNS = 0x0008;
    protected final static int ENCODING_FEATURE_STRICT_HEADERS = 0x0010;

    protected final static int DEFAULT_ENCODING_FEATURES = 0;

    protected final static char[] NO_CHARS = new char[0];

    /*
    /**********************************************************************
    /* Constants, default settings
    /**********************************************************************
     */

    /**
     * Default separator for column values is comma (hence "Comma-Separated Values")
     */
    public final static char DEFAULT_COLUMN_SEPARATOR = ',';

    /**
     * Default separator for array elements within a column value is
     * semicolon.
     */
    public final static String DEFAULT_ARRAY_ELEMENT_SEPARATOR = ";";

    /**
     * Marker for the case where no array element separator is used
     */
    public final static String NO_ARRAY_ELEMENT_SEPARATOR = "";

    /**
     * By default no "any properties" (properties for 'extra' columns; ones
     * not specified in schema) are used, so <code>null</code> is used as marker.
     */
    public final static String DEFAULT_ANY_PROPERTY_NAME = null;
    
    public final static char DEFAULT_QUOTE_CHAR = '"';

    /**
     * By default, nulls are written as empty Strings (""); and no coercion
     * is performed from any String (higher level databind may, however,
     * coerce Strings into Java nulls).
     * To use automatic coercion on reading, null value must be set explicitly
     * to empty String ("").
     */
    public final static char[] DEFAULT_NULL_VALUE = null;
    
    /**
     * By default, no escape character is used -- this is denoted by
     * int value that does not map to a valid character
     */
    public final static int DEFAULT_ESCAPE_CHAR = -1;

    public final static char[] DEFAULT_LINEFEED = "\n".toCharArray();

    /**
     * Default upper bound on the number of columns a header line read from
     * input may define: {@value}. Same value historically enforced by
     * {@code CsvParser.MAX_COLUMNS}; override per-schema with
     * {@link #withMaxColumns(int)}.
     *
     * @since 3.1.10
     */
    public final static int DEFAULT_MAX_COLUMNS = 99999;

    /*
    /**********************************************************************
    /* Constants, other
    /**********************************************************************
     */
    
    protected final static Column[] NO_COLUMNS = new Column[0];
    
    /*
    /**********************************************************************
    /* Helper classes
    /**********************************************************************
     */

    /**
     * Enumeration that defines optional type indicators that can be passed
     * with schema. If used type is used to determine type of
     * {@link tools.jackson.core.JsonToken}
     * that column values are exposed as.
     */
    public enum ColumnType
    {
        /**
         * Default type if not explicitly defined; value will
         * be presented as <code>VALUE_STRING</code> by parser,
         * that is, no type-inference is performed, and value is
         * not trimmed.
         *<p>
         * Note that this type allows coercion into array, if higher
         * level application calls
         * {@link tools.jackson.core.JsonParser#isExpectedStartArrayToken},
         * unlike more explicit types.
         */
        STRING,

        /**
         * Value is considered to be a String, except that tokens
         * "null", "true" and "false" are recognized as matching
         * tokens and reported as such;
         * and values are trimmed (leading/trailing white space)
         */
        STRING_OR_LITERAL,
        
        /**
         * Value should be a number, but literals "null", "true" and "false"
         * are also understood, and an empty String is considered null.
         * Values are also trimmed (leading/trailing white space)
         * Other non-numeric Strings may cause parsing exception.
         */
        NUMBER,

        /**
         * Value is taken to be a number (if it matches valid JSON number
         * formatting rules), literal (null, true or false) or String,
         * depending on best match.
         * Values are also trimmed (leading/trailing white space)
         */
        NUMBER_OR_STRING,

        /**
         * Value is expected to be a boolean ("true", "false") String,
         * or "null", or empty String (equivalent to null).
         * Values are trimmed (leading/trailing white space).
         * Values other than indicated above may result in an exception.
         */
        BOOLEAN,
        
        /**
         * Value will be a multi-value sequence, separated by array element
         * separator. Element type itself may be any scalar type (that is, number
         * or String) and will not be optimized.
         * Separator may be overridden on per-column basis.
         *<p>
         * Note that this type is used for generic concept of multiple values, and
         * not specifically to match Java arrays: data-binding may match such columns
         * to {@link java.util.Collection}s as well, or even other types as necessary.
         */
        ARRAY,
        
        ;
    }

    /**
     * Representation of info for a single column
     */
    public static class Column implements java.io.Serializable
    {
        private static final long serialVersionUID = 1L;

        public final static Column PLACEHOLDER = new Column(0, "");
        
        private final String _name;
        private final int _index;
        private final ColumnType _type;

        private final String _arrayElementSeparator;

        /**
         * Value decorator used for this column, if any; {@code null} if none.
         * Used to add decoration on serialization (writing) and remove decoration
         * on deserialization (reading).
         */
        private final CsvValueDecorator _valueDecorator;

        /**
         * Link to the next column within schema, if one exists;
         * null for the last column.
         */
        private final Column _next;
        
        public Column(int index, String name) {
            this(index, name, ColumnType.STRING, "");
        }

        public Column(int index, String name, ColumnType type) {
            this(index, name, type, "");
        }

        public Column(int index, String name, ColumnType type, String arrayElementSep)
        {
            _index = index;
            _name = name;
            _type = type;
            _arrayElementSeparator = _validArrayElementSeparator(arrayElementSep);
            _valueDecorator = null;
            _next = null;
        }

        public Column(Column src, Column next) {
            this(src, src._index, src._valueDecorator, next);
        }

        protected Column(Column src, int index, Column next) {
            this(src, index, src._valueDecorator, next);
        }

        protected Column(Column src, CsvValueDecorator valueDecorator) {
            this(src, src._index, valueDecorator, src._next);
        }

        protected Column(Column src, int index, CsvValueDecorator valueDecorator,
                Column next)
        {
            _index = index;
            _name = src._name;
            _type = src._type;
            _arrayElementSeparator = src._arrayElementSeparator;
            _valueDecorator = valueDecorator;
            _next = next;
        }

        public Column withName(String newName) {
            if (_name == newName) {
                return this;
            }
            return new Column(_index, newName, _type, _arrayElementSeparator);
        }

        public Column withType(ColumnType newType) {
            if (newType == _type) {
                return this;
            }
            return new Column(_index, _name, newType, _arrayElementSeparator);
        }

        public Column withArrayElementSeparator(String separator) {
            String sep = _validArrayElementSeparator(separator);
            if (_arrayElementSeparator.equals(sep)) {
                return this;
            }
            return new Column(_index, _name, _type, sep);
        }

        public Column withValueDecorator(CsvValueDecorator valueDecorator) {
            if (valueDecorator == _valueDecorator) {
                return this;
            }
            return new Column(this, valueDecorator);
        }

        public Column withNext(Column next) {
            if (_next == next) {
                return this;
            }
            return new Column(this, next);
        }

        public Column withNext(int index, Column next) {
            if ((_index == index) && (_next == next)) {
                return this;
            }
            return new Column(this, index, next);
        }
        
        public int getIndex() { return _index; }
        public String getName() { return _name; }
        public ColumnType getType() { return _type; }

        public Column getNext() { return _next; }

        /**
         * Access that returns same as {@link #getNext} iff name of that
         * column is same as given name
         */
        public Column getNextWithName(String name) {
            if (_next != null && name.equals(_next._name)) {
                return _next;
            }
            return null;
        }

        public boolean hasName(String n) {
            return (_name == n) || _name.equals(n);
        }

        public String getArrayElementSeparator() { return _arrayElementSeparator; }

        public CsvValueDecorator getValueDecorator() { return _valueDecorator; }

        public boolean isArray() {
            return (_type == ColumnType.ARRAY);
        }
    }
    
    /**
     * Class used for building {@link CsvSchema} instances.
     */
    public static class Builder
    {
        protected final ArrayList<Column> _columns = new ArrayList<Column>();

        /**
         * Bit-flag for general-purpose on/off features.
         */
        protected int _encodingFeatures = DEFAULT_ENCODING_FEATURES;
        
        /**
         * First (and usually only) character of the column separator.
         */
        protected char _columnSeparator = DEFAULT_COLUMN_SEPARATOR;

        /**
         * Full column separator, if it has more than one character; {@code null}
         * if {@link #_columnSeparator} is all there is.
         *
         * @since 3.4
         */
        protected String _multiCharColumnSeparator;

        protected String _arrayElementSeparator = DEFAULT_ARRAY_ELEMENT_SEPARATOR;

        /**
         * If "any properties" (properties for 'extra' columns; ones
         * not specified in schema) are enabled, they are mapped to
         * this name: leaving it as {@code null} disables use of
         * "any properties" (and they are either ignored, or an exception
         * is thrown, depending on other settings); setting it to a non-null
         * String value will expose all extra properties under one specified
         * name. 
         */
        protected String _anyPropertyName = DEFAULT_ANY_PROPERTY_NAME;
        
        // note: need to use int to allow -1 for 'none'
        protected int _quoteChar = DEFAULT_QUOTE_CHAR;

        // note: need to use int to allow -1 for 'none'
        protected int _escapeChar = DEFAULT_ESCAPE_CHAR;
        
        protected char[] _lineSeparator = DEFAULT_LINEFEED;

        protected char[] _nullValue = DEFAULT_NULL_VALUE;

        /**
         * @since 3.1.10
         */
        protected int _maxColumns = DEFAULT_MAX_COLUMNS;

        public Builder() { }

        /**
         * "Copy" constructor which creates builder that has settings of
         * given source schema
         */
        public Builder(CsvSchema src)
        {
            for (Column col : src._columns) {
                _columns.add(col);
            }
            _encodingFeatures = src._features;
            _columnSeparator = src._columnSeparator;
            final String sep = src.getColumnSeparatorString();
            _multiCharColumnSeparator = (sep.length() == 1) ? null : sep;
            _arrayElementSeparator = src._arrayElementSeparator;
            _quoteChar = src._quoteChar;
            _escapeChar = src._escapeChar;
            _lineSeparator = src._lineSeparator;
            _nullValue = src._nullValue;
            _anyPropertyName = src._anyPropertyName;
            // Use accessor, not field: schema deserialized from pre-3.1.10 has 0 here
            _maxColumns = src.getMaxColumns();
        }

        /**
         * NOTE: does NOT check for duplicate column names so it is possibly to
         * accidentally add duplicates.
         */
        public Builder addColumn(String name) {
            int index = _columns.size();
            return addColumn(new Column(index, name));
        }

        /**
         * Add column with given name, and with changes to apply (as specified
         * by second argument, {@code transformer}).
         * NOTE: does NOT check for duplicate column names so it is possibly to
         * accidentally add duplicates.
         *
         * @param name Name of column to add
         * @param transformer Changes to apply to column definition
         */
        public Builder addColumn(String name, UnaryOperator<Column> transformer) {
            Column col = transformer.apply(new Column(_columns.size(), name));
            return addColumn(col);
        }

        /**
         * NOTE: does NOT check for duplicate column names so it is possibly to
         * accidentally add duplicates.
         */
        public Builder addColumn(String name, ColumnType type) {
            int index = _columns.size();
            return addColumn(new Column(index, name, type));
        }

        /**
         * Add column with given name, and with changes to apply (as specified
         * by second argument, {@code transformer}).
         * NOTE: does NOT check for duplicate column names so it is possibly to
         * accidentally add duplicates.
         *
         * @param name Name of column to add
         * @param type Type of the column to add
         * @param transformer Changes to apply to column definition
         */
        public Builder addColumn(String name, ColumnType type,
                UnaryOperator<Column> transformer) {
            Column col = transformer.apply(new Column(_columns.size(), name, type));
            return addColumn(col);
        }

        /**
         * NOTE: does NOT check for duplicate column names so it is possibly to
         * accidentally add duplicates.
         */
        public Builder addColumn(Column c) {
            _columns.add(c);
            return this;
        }

        /**
         * NOTE: does NOT check for duplicate column names so it is possibly to
         * accidentally add duplicates.
         */
        public Builder addColumns(Iterable<Column> cs) {
            for (Column c : cs) {
                _columns.add(c);
            }
            return this;
        }

        /**
         * NOTE: does NOT check for duplicate column names so it is possibly to
         * accidentally add duplicates.
         */
        public Builder addColumns(Iterable<String> names, ColumnType type) {
            Builder result = this;
            for (String name : names) {
                result = addColumn(name, type);
            }
            return result;
        }

        /**
         * NOTE: unlike many other add methods, this method DOES check for, and
         * discard, possible duplicate columns: that is, if this builder already
         * has a column with same name as column to be added, existing column
         * is retained and new column ignored.
         */
        public Builder addColumnsFrom(CsvSchema schema) {
            Builder result = this;
            for (Column col : schema) {
                if (!hasColumn(col.getName())) {
                    result = result.addColumn(col);
                }
            }
            return result;
        }

        public Builder addArrayColumn(String name) {
            int index = _columns.size();
            return addColumn(new Column(index, name, ColumnType.ARRAY, ""));
        }

        /**
         * @since 2.7
         */
        public Builder addArrayColumn(String name, String elementSeparator) {
            int index = _columns.size();
            return addColumn(new Column(index, name, ColumnType.ARRAY, elementSeparator));
        }
        public Builder addNumberColumn(String name) {
            int index = _columns.size();
            return addColumn(new Column(index, name, ColumnType.NUMBER));
        }
        public Builder addBooleanColumn(String name) {
            int index = _columns.size();
            return addColumn(new Column(index, name, ColumnType.BOOLEAN));
        }

        public Builder renameColumn(int index, String newName) {
            _checkIndex(index);
            _columns.set(index, _columns.get(index).withName(newName));
            return this;
        }

        public Builder replaceColumn(int index, Column c) {
            _checkIndex(index);
            _columns.set(index, c);
            return this;
        }

        /**
         * @since 2.16
         */
        public Builder removeColumn(int index) {
            _checkIndex(index);
            _columns.remove(index);
            return this;
        }

        /**
         * Method for renaming an existing column, located by its current name
         * instead of by index.
         *
         * @param oldName Current name of the column to rename
         * @param newName New name to assign to the column
         *
         * @throws IllegalArgumentException if no column with given {@code oldName} exists
         *
         * @since 3.3
         */
        public Builder renameColumn(String oldName, String newName) {
            return renameColumn(_columnIndex(oldName), newName);
        }

        /**
         * Method for replacing an existing column, located by its current name
         * instead of by index.
         *<p>
         * NOTE: index of the replacement column {@code c} is ignored (as with
         * {@link #replaceColumn(int, Column)}): columns are renumbered to match
         * their actual position when {@link #build()} is called. Caller hence does
         * not need to know index of the column being replaced.
         *
         * @param name Name of the column to replace
         * @param c Column definition to use as replacement
         *
         * @throws IllegalArgumentException if no column with given {@code name} exists
         *
         * @since 3.3
         */
        public Builder replaceColumn(String name, Column c) {
            return replaceColumn(_columnIndex(name), c);
        }

        /**
         * Method for removing an existing column, located by its name instead
         * of by index.
         *
         * @param name Name of the column to remove
         *
         * @throws IllegalArgumentException if no column with given {@code name} exists
         *
         * @since 3.3
         */
        public Builder removeColumn(String name) {
            return removeColumn(_columnIndex(name));
        }

        /**
         * Helper method called to drop the last collected column name if
         * it is empty: called if {link CsvParser.Feature#ALLOW_TRAILING_COMMA}
         * enabled to remove the last entry after being added initially.
         *
         * @since 2.11.2
         */
        public void dropLastColumnIfEmpty() {
            final int ix = _columns.size() - 1;
            if (ix >= 0) {
                if (_columns.get(ix).getName().isEmpty()) {
                    _columns.remove(ix);
                }
            }
        }

        public Builder setColumnType(int index, ColumnType type) {
            _checkIndex(index);
            _columns.set(index, _columns.get(index).withType(type));
            return this;
        }

        /**
         * Method for changing type of an existing column, located by its name
         * instead of by index.
         *
         * @param name Name of the column to change type of
         * @param type Type to assign to the column
         *
         * @throws IllegalArgumentException if no column with given {@code name} exists
         *
         * @since 3.3
         */
        public Builder setColumnType(String name, ColumnType type) {
            return setColumnType(_columnIndex(name), type);
        }

        public Builder removeArrayElementSeparator(int index) {
            _checkIndex(index);
            _columns.set(index, _columns.get(index).withArrayElementSeparator(""));
            return this;
        }

        /**
         * Method for removing array element separator of an existing column,
         * located by its name instead of by index.
         *
         * @param name Name of the column to remove array element separator of
         *
         * @throws IllegalArgumentException if no column with given {@code name} exists
         *
         * @since 3.3
         */
        public Builder removeArrayElementSeparator(String name) {
            return removeArrayElementSeparator(_columnIndex(name));
        }

        /**
         * @since 2.7
         */
        public Builder setArrayElementSeparator(int index, String sep) {
            _checkIndex(index);
            _columns.set(index, _columns.get(index).withArrayElementSeparator(sep));
            return this;
        }

        /**
         * Method for setting array element separator of an existing column,
         * located by its name instead of by index.
         *<p>
         * NOTE: not to be confused with single-argument
         * {@link #setArrayElementSeparator(String)}, which sets the schema-wide
         * default separator instead of that of a single column.
         *
         * @param name Name of the column to set array element separator of
         * @param sep Array element separator to assign to the column
         *
         * @throws IllegalArgumentException if no column with given {@code name} exists
         *
         * @since 3.3
         */
        public Builder setArrayElementSeparator(String name, String sep) {
            return setArrayElementSeparator(_columnIndex(name), sep);
        }

        public Builder setAnyPropertyName(String name) {
            _anyPropertyName = name;
            return this;
        }

        public Builder clearColumns() {
            _columns.clear();
            return this;
        }

        public int size() {
            return _columns.size();
        }

        public Iterator<Column> getColumns() {
            return _columns.iterator();
        }

        /**
         *<p>
         * NOTE: this method requires linear scan over existing columns
         * so it may be more efficient to use other types of lookups if
         * available (for example, {@link CsvSchema#column(String)} has a
         * hash lookup to use).
         *
         * @since 2.9
         */
        public boolean hasColumn(String name) {
            return columnIndex(name) >= 0;
        }

        /**
         * Method for finding index of the column with given name, if any.
         *<p>
         * NOTE: this method requires linear scan over existing columns
         * so it may be more efficient to use other types of lookups if
         * available (for example, {@link CsvSchema#columnIndex(String)} has a
         * hash lookup to use).
         *
         * @param name Name of column to find
         *
         * @return Index of the first column with given name, if one exists;
         *    {@code -1} if not
         *
         * @since 3.3
         */
        public int columnIndex(String name) {
            for (int i = 0, end = _columns.size(); i < end; ++i) {
                if (_columns.get(i).getName().equals(name)) {
                    return i;
                }
            }
            return -1;
        }

        /**
         * Method for specifying whether Schema should indicate that
         * a header line (first row that contains column names) is to be
         * used for reading and writing or not.
         *<p>
         * NOTE: when the schema already has columns defined, enabling this flag
         * alone will cause the header line to be consumed but will NOT reorder
         * the schema columns to match the CSV header order — columns are matched
         * by position. To match columns by header name instead, also call
         * {@link #setReorderColumns(boolean) setReorderColumns(true)}.
         *
         * @see #setReorderColumns(boolean)
         */
        public Builder setUseHeader(boolean b) {
            _feature(ENCODING_FEATURE_USE_HEADER, b);
            return this;
        }

        /**
         * Use in combination with {@link #setUseHeader(boolean)}.  When the use-header
         * flag is set, enabling this setting will cause the parser to rebuild the
         * schema column order from the actual CSV header line, matching columns
         * by name (while preserving their types from the original schema).
         * Without this, columns are matched by position only, regardless of header names.
         *
         * @param b {@code true} to enable column reordering from CSV header,
         *  {@code false} to disable (default)
         * @return This Builder instance
         *
         * @see #setUseHeader(boolean)
         * @since 2.7
         */
        public Builder setReorderColumns(boolean b) {
            _feature(ENCODING_FEATURE_REORDER_COLUMNS, b);
            return this;
        }

        /**
         * Use in combination with {@link #setUseHeader}. When `strict-headers`
         * is set, encoder will ensure the headers are in the order
         * of the schema; if order differs, an exception is thrown.
         *
         * @param b Enable / Disable this setting
         * @return This Builder instance
         *
         * @since 2.7
         */
        public Builder setStrictHeaders(boolean b) {
            _feature(ENCODING_FEATURE_STRICT_HEADERS, b);
            return this;
        }

        /**
         * Method for specifying whether Schema should indicate that
         * the first line that is not a header (if header handling enabled)
         * should be skipped in its entirety.
         */
        public Builder setSkipFirstDataRow(boolean b) {
            _feature(ENCODING_FEATURE_SKIP_FIRST_DATA_ROW, b);
            return this;
        }

        /**
         * Method for specifying whether Schema should indicate that
         * "hash comments" (lines where the first non-whitespace character
         * is '#') are allowed; if so, they will be skipped without processing.
         * 
         * @since 2.5
         */
        public Builder setAllowComments(boolean b) {
            _feature(ENCODING_FEATURE_ALLOW_COMMENTS, b);
            return this;
        }
        
        protected final void _feature(int feature, boolean state) {
            _encodingFeatures = state ? (_encodingFeatures | feature) : (_encodingFeatures & ~feature);
        }

        /**
         * Method for specifying character used to separate column
         * values.
         * Default is comma (',').
         */
        public Builder setColumnSeparator(char c) {
            _columnSeparator = c;
            _multiCharColumnSeparator = null;
            return this;
        }

        /**
         * Method for specifying separator, of one or more characters, used to
         * separate column values; see {@link CsvSchema#withColumnSeparator(String)}
         * for details.
         * Default is comma (",").
         *
         * @param sep Column separator to use; must not be {@code null} or empty
         *
         * @since 3.4
         */
        public Builder setColumnSeparator(String sep) {
            _validColumnSeparator(sep);
            _columnSeparator = sep.charAt(0);
            _multiCharColumnSeparator = (sep.length() == 1) ? null : sep;
            return this;
        }

        /**
         * Method for specifying character used to separate array element
         * values.
         * Default value is semicolon (";")
         *
         * @since 2.7
         */
        public Builder setArrayElementSeparator(String separator) {
            _arrayElementSeparator = _validArrayElementSeparator(separator);
            return this;
        }

        /**
         * @since 2.7
         */
        public Builder disableArrayElementSeparator() {
            _arrayElementSeparator = NO_ARRAY_ELEMENT_SEPARATOR;
            return this;
        }

        
        /**
         * Method for specifying character used for optional quoting
         * of values.
         * Default is double-quote ('"').
         */
        public Builder setQuoteChar(char c) {
            _quoteChar = c;
            return this;
        }

        /**
         * @since 2.4
         */
        public Builder disableQuoteChar() {
            _quoteChar = -1;
            return this;
        }
        
        /**
         * Method for specifying character used for optional escaping
         * of characters in quoted String values.
         * Default is "not used", meaning that no escaping used.
         */
        public Builder setEscapeChar(char c) {
            _escapeChar = c;
            return this;
        }

        /**
         * Method for specifying that no escape character is to be used
         * with CSV documents this schema defines.
         */
        public Builder disableEscapeChar() {
            _escapeChar = -1;
            return this;
        }
        
        public Builder setLineSeparator(String lf) {
            _lineSeparator = lf.toCharArray();
            return this;
        }

        public Builder setLineSeparator(char lf) {
            _lineSeparator = new char[] { lf };
            return this;
        }

        public Builder setNullValue(String nvl) {
            return setNullValue((nvl == null) ? null : nvl.toCharArray());
        }

        public Builder setNullValue(char[] nvl) {
            _nullValue = nvl;
            return this;
        }

        /**
         * Sets the maximum number of columns a header line read from input may
         * define; see {@link CsvSchema#withMaxColumns(int)} for details.
         * Defaults to {@link CsvSchema#DEFAULT_MAX_COLUMNS}.
         *
         * @param max Maximum number of header columns to allow; must be at least 1
         *
         * @since 3.1.10
         */
        public Builder setMaxColumns(int max) {
            if (max < 1) {
                throw new IllegalArgumentException("Illegal maxColumns value ("+max+"), must be at least 1");
            }
            _maxColumns = max;
            return this;
        }

        public CsvSchema build()
        {
            Column[] cols = _columns.toArray(new Column[_columns.size()]);
            CsvSchema schema = new CsvSchema(cols, _encodingFeatures,
                    _columnSeparator, _quoteChar, _escapeChar,
                    _lineSeparator, _arrayElementSeparator,
                    _nullValue, _anyPropertyName);
            if (_multiCharColumnSeparator != null) {
                schema = schema.withColumnSeparator(_multiCharColumnSeparator);
            }
            // Non-positive value (not settable via `setMaxColumns()`) means "default",
            // same as with `CsvSchema.getMaxColumns()`
            return ((_maxColumns == DEFAULT_MAX_COLUMNS) || (_maxColumns < 1))
                    ? schema : schema.withMaxColumns(_maxColumns);
        }

        protected void _checkIndex(int index) {
            if (index < 0 || index >= _columns.size()) {
                throw new IllegalArgumentException("Illegal index "+index+"; only got "+_columns.size()+" columns");
            }
        }

        /**
         * Helper method for finding index of the column with given name, for
         * use by name-based mutators; same as {@link #columnIndex(String)} except
         * that a missing column is reported as an exception instead of {@code -1}.
         *
         * @param name Name of the column to find
         *
         * @return Index of the first column with given name
         *
         * @throws IllegalArgumentException if no column with given {@code name} exists
         *
         * @since 3.3
         */
        protected int _columnIndex(String name) {
            int ix = columnIndex(name);
            if (ix < 0) {
                throw new IllegalArgumentException("No column '"+name+"' in CsvSchema.Builder (known columns: "
                        +_columnNames()+")");
            }
            return ix;
        }

        /**
         * Helper method for constructing List of names of currently included
         * columns, for use in exception messages.
         *
         * @since 3.3
         */
        private List<String> _columnNames() {
            List<String> names = new ArrayList<>(_columns.size());
            for (int i = 0, end = _columns.size(); i < end; ++i) {
                names.add(_columns.get(i).getName());
            }
            return names;
        }
    }

    /*
    /**********************************************************************
    /* Configuration, construction
    /**********************************************************************
     */

    /**
     * Column definitions, needed for optional header and/or mapping
     * of field names to column positions.
     */
    protected final Column[] _columns;
    
    protected final Map<String,Column> _columnsByName;

    /**
     * Bitflag for general-purpose on/off features.
     * 
     * @since 2.5 (final since 2.19)
     */
    protected final int _features;

    /**
     * First (and usually only) character of the column separator.
     */
    protected final char _columnSeparator;

    /**
     * Full column separator, including the first character.
     * Note that this is {@code null} for instances deserialized from a schema written
     * by a pre-3.4 version, so {@link #getColumnSeparatorString()} should be used for access.
     *
     * @since 3.4
     */
    protected final String _columnSeparatorString;

    protected final String _arrayElementSeparator;
    
    protected final int _quoteChar;
    
    protected final int _escapeChar;
    
    protected final char[] _lineSeparator;

    /**
     * @since 2.5
     */
    protected final char[] _nullValue;

    protected transient String _nullValueAsString;

    /**
     * If "any properties" (properties for 'extra' columns; ones
     * not specified in schema) are enabled, they are mapped to
     * this name: leaving it as <code>null</code> disables use of
     * "any properties" (and they are either ignored, or an exception
     * is thrown, depending on other settings); setting it to a non-null
     * String value will expose all extra properties under one specified
     * name. 
     *
     * @since 2.7
     */
    protected final String _anyPropertyName;

    /**
     * Upper bound on the number of columns a header line may define, enforced
     * by {@code CsvParser} when a schema is built from (or skips) the header.
     * Defaults to {@link #DEFAULT_MAX_COLUMNS}.
     *
     * @since 3.1.10
     */
    protected final int _maxColumns;

    /**
     * @since 2.7
     */
    public CsvSchema(Column[] columns, int features,
            char columnSeparator, int quoteChar, int escapeChar,
            char[] lineSeparator, String arrayElementSeparator,
            char[] nullValue, String anyPropertyName)
    {
        if (columns == null) {
            columns = NO_COLUMNS;
        } else {
            columns = _link(columns);
        }
        _columns = columns;
        _features = features;
        _columnSeparator = columnSeparator;
        _columnSeparatorString = String.valueOf(columnSeparator);
        _arrayElementSeparator = arrayElementSeparator;
        _quoteChar = quoteChar;
        _escapeChar = escapeChar;
        _lineSeparator = lineSeparator;
        _nullValue = nullValue;
        _anyPropertyName = anyPropertyName;
        _maxColumns = DEFAULT_MAX_COLUMNS;

        // and then we may need to create a mapping
        if (_columns.length == 0) {
            _columnsByName = Map.of();
        } else {
            _columnsByName = new LinkedHashMap<>(4 + _columns.length);
            for (Column c : _columns) {
                _columnsByName.put(c.getName(), c);
            }
        }
    }

    /**
     * @deprecated Since 3.1.10 use variant that also takes {@code maxColumns}.
     *   Note that this constructor sets {@code maxColumns} to
     *   {@link #DEFAULT_MAX_COLUMNS}: subclasses that use it to implement
     *   {@code withXxx()} methods lose any limit set with
     *   {@link #withMaxColumns(int)}.
     */
    @Deprecated // since 3.1.10
    protected CsvSchema(Column[] columns, int features,
            char columnSeparator, int quoteChar, int escapeChar,
            char[] lineSeparator, String arrayElementSeparator,
            char[] nullValue,
            Map<String,Column> columnsByName, String anyPropertyName)
    {
        this(columns, features, String.valueOf(columnSeparator), quoteChar, escapeChar,
                lineSeparator, arrayElementSeparator, nullValue,
                columnsByName, anyPropertyName, DEFAULT_MAX_COLUMNS);
    }

    /**
     * @deprecated Since 3.4 use variant that takes {@code columnSeparator} as
     *   {@code String}.
     *   Note that subclasses that use this constructor to implement
     *   {@code withXxx()} methods lose all but the first character of a separator
     *   set with {@link #withColumnSeparator(String)}.
     *
     * @since 3.1.10
     */
    @Deprecated // since 3.4
    protected CsvSchema(Column[] columns, int features,
            char columnSeparator, int quoteChar, int escapeChar,
            char[] lineSeparator, String arrayElementSeparator,
            char[] nullValue,
            Map<String,Column> columnsByName, String anyPropertyName,
            int maxColumns)
    {
        this(columns, features, String.valueOf(columnSeparator), quoteChar, escapeChar,
                lineSeparator, arrayElementSeparator, nullValue,
                columnsByName, anyPropertyName, maxColumns);
    }

    /**
     * Copy constructor used for creating variants using
     * <code>withXxx()</code> methods.
     *
     * @since 3.4
     */
    protected CsvSchema(Column[] columns, int features,
            String columnSeparator, int quoteChar, int escapeChar,
            char[] lineSeparator, String arrayElementSeparator,
            char[] nullValue,
            Map<String,Column> columnsByName, String anyPropertyName,
            int maxColumns)
    {
        _columns = columns;
        _features = features;
        _columnSeparatorString = _validColumnSeparator(columnSeparator);
        _columnSeparator = columnSeparator.charAt(0);
        _quoteChar = quoteChar;
        _escapeChar = escapeChar;
        _lineSeparator = lineSeparator;
        _arrayElementSeparator = arrayElementSeparator;
        _nullValue = nullValue;
        _columnsByName = columnsByName;
        _anyPropertyName = anyPropertyName;
        _maxColumns = maxColumns;
    }

    /**
     * Copy constructor used for creating variants using
     * <code>sortedBy()</code> methods.
     */
    protected CsvSchema(CsvSchema base, Column[] columns)
    {
        _columns = _link(columns);
        _features = base._features;
        _columnSeparator = base._columnSeparator;
        _columnSeparatorString = base.getColumnSeparatorString();
        _quoteChar = base._quoteChar;
        _escapeChar = base._escapeChar;
        _lineSeparator = base._lineSeparator;
        _arrayElementSeparator = base._arrayElementSeparator;
        _nullValue = base._nullValue;
        _anyPropertyName = base._anyPropertyName;
        _maxColumns = base._maxColumns;

        // and then we may need to create a mapping
        if (_columns.length == 0) {
            _columnsByName = Map.of();
        } else {
            _columnsByName = new LinkedHashMap<>(4 + _columns.length);
            for (Column c : _columns) {
                _columnsByName.put(c.getName(), c);
            }
        }
    }
    
    /**
     * Copy constructor used for creating variants for on/off features
     * 
     * @since 2.5
     */
    protected CsvSchema(CsvSchema base, int features) {
        _columns = base._columns;
        _features = features;
        _columnSeparator = base._columnSeparator;
        _columnSeparatorString = base.getColumnSeparatorString();
        _quoteChar = base._quoteChar;
        _escapeChar = base._escapeChar;
        _lineSeparator = base._lineSeparator;
        _arrayElementSeparator = base._arrayElementSeparator;
        _nullValue = base._nullValue;
        _anyPropertyName = base._anyPropertyName;
        _columnsByName = base._columnsByName;
        _maxColumns = base._maxColumns;
    }

    /**
     * Helper method used for chaining columns together using next-linkage,
     * as well as ensuring that indexes are correct.
     */
    private static Column[] _link(Column[] orig)
    {
        int i = orig.length;
        Column[] result = new Column[i];
        Column prev = null;
        for (; --i >= 0; ) {
            Column curr = orig[i].withNext(i, prev);
            result[i] = curr;
            prev = curr;
        }
        return result;
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Accessor for creating a "default" CSV schema instance, with following
     * settings:
     *<ul>
     * <li>Does NOT use header line
     *  </li>
     * <li>Uses double quotes ('"') for quoting of field values (if necessary)
     *  </li>
     * <li>Uses comma (',') as the field separator
     *  </li>
     * <li>Uses Unix linefeed ('\n') as row separator
     *  </li>
     * <li>Does NOT use any escape characters
     *  </li>
     * <li>Does NOT have any columns defined
     *  </li>
     * </ul>
     */
    public static CsvSchema emptySchema() {
        return builder().build();
    }
    
    /**
     * Helper method for constructing Builder that can be used to create modified
     * schema.
     */
    public Builder rebuild() {
        return new Builder(this);
    }

    /*
    /**********************************************************************
    /* Mutant factories
    /**********************************************************************
     */
    
    public CsvSchema withUseHeader(boolean state) {
        return _withFeature(ENCODING_FEATURE_USE_HEADER, state);
    }

    /**
     * Returns a clone of this instance with column reordering enabled or disabled.
     * Only meaningful when used in combination with {@link #withHeader()}.
     *<p>
     * When this is enabled (and the schema uses a header line), the parser will
     * rebuild the column ordering from the actual CSV header, matching columns
     * by name against those defined in the schema (preserving their types).
     * This allows parsing CSV files whose column order differs from the order
     * in which columns were defined in the schema (for example, via
     * {@link CsvMapper#schemaFor(Class)}).
     *<p>
     * When disabled (the default), columns are matched by <b>position only</b>:
     * the first CSV value maps to the first schema column, the second to the
     * second, and so on — regardless of what the header names say.
     *
     * @param state     {@code true} to enable column reordering from CSV header,
     *                  {@code false} to disable (default)
     * @return          A copy of this schema with the updated setting
     *
     * @see #withHeader()
     * @since 2.7
     */
    public CsvSchema withColumnReordering(boolean state) {
        return _withFeature(ENCODING_FEATURE_REORDER_COLUMNS, state);
    }

    /**
     * Returns a clone of this instance by changing or setting the
     * strict headers flag
     *
     * @param state     New value for setting
     * @return          A copy of itself, ensuring the setting for
     *                  the strict headers feature.
     * @since 2.7
     */
    public CsvSchema withStrictHeaders(boolean state) {
        return _withFeature(ENCODING_FEATURE_STRICT_HEADERS, state);
    }

    /**
     * Helper method for constructing and returning schema instance that
     * is similar to this one, except that it will be using header line
     * (first row of CSV content used for reading and/or writing column names).
     *&lt;p&gt;
     * NOTE: when this schema already has columns defined (for example, via
     * {@link CsvMapper#schemaFor(Class)}), and the CSV input has a header line
     * with columns in a different order than defined in the schema, columns
     * will be matched by their <b>position</b> in the schema — not by
     * the header names — unless {@link #withColumnReordering(boolean)} is
     * also enabled. Without column reordering, the header line is consumed
     * (validated or skipped) but does NOT change the column order of the schema.
     * This can lead to values being mapped to wrong properties if the CSV column
     * order differs from the schema column order.
     *<p>
     * To use header names for column matching regardless of order, call:
     *<pre>
     *   schema.withHeader().withColumnReordering(true)
     *</pre>
     * Alternatively, if you do not need type information from the schema,
     * use {@link CsvSchema#emptySchema()}{@code .withHeader()} which always
     * builds its column definitions from the header line.
     *
     * @see #withColumnReordering(boolean)
     */
    public CsvSchema withHeader() {
        return _withFeature(ENCODING_FEATURE_USE_HEADER, true);
    }

    /**
     * Helper method for constructing and returning schema instance that
     * is similar to this one, except that it will not be using header line.
     */
    public CsvSchema withoutHeader() {
        return _withFeature(ENCODING_FEATURE_USE_HEADER, false);
    }

    public CsvSchema withSkipFirstDataRow(boolean state) {
        return _withFeature(ENCODING_FEATURE_SKIP_FIRST_DATA_ROW, state);
    }

    /**
     * Method to indicate whether "hash comments" are allowed
     * for document described by this schema.
     * 
     * @since 2.5
     */
    public CsvSchema withAllowComments(boolean state) {
        return _withFeature(ENCODING_FEATURE_ALLOW_COMMENTS, state);
    }

    /**
     * Method to indicate that "hash comments" ARE allowed
     * for document described by this schema.
     * 
     * @since 2.5
     */
    public CsvSchema withComments() {
        return _withFeature(ENCODING_FEATURE_ALLOW_COMMENTS, true);
    }

    /**
     * Method to indicate that "hash comments" are NOT allowed for document
     * described by this schema.
     * 
     * @since 2.5
     */
    public CsvSchema withoutComments() {
        return _withFeature(ENCODING_FEATURE_ALLOW_COMMENTS, false);
    }

    protected CsvSchema _withFeature(int feature, boolean state) {
        int newFeatures = state ? (_features | feature) : (_features & ~feature);
        return (newFeatures == _features) ? this : new CsvSchema(this, newFeatures);
    }

    /**
     * Mutant factory method for constructing a schema that uses given character
     * as the column separator.
     */
    public CsvSchema withColumnSeparator(char sep) {
        return withColumnSeparator(String.valueOf(sep));
    }

    /**
     * Mutant factory method for constructing a schema that uses given String,
     * of one or more characters, as the column separator: for example {@code "||"}
     * or {@code "[|]"}.
     *<p>
     * When reading, only the full separator separates columns: a partial match is
     * regular content. When writing, values that contain the first character of
     * the separator are quoted (if quoting is enabled).
     *
     * @param sep Column separator to use; must not be {@code null} or empty
     *
     * @since 3.4
     */
    public CsvSchema withColumnSeparator(String sep) {
        return getColumnSeparatorString().equals(sep) ? this :
            new CsvSchema(_columns, _features,
                    sep, _quoteChar, _escapeChar, _lineSeparator, _arrayElementSeparator,
                    _nullValue, _columnsByName, _anyPropertyName, _maxColumns);
    }

    public CsvSchema withQuoteChar(char c) {
        return (_quoteChar == c) ? this :
            new CsvSchema(_columns, _features,
                    getColumnSeparatorString(), c, _escapeChar, _lineSeparator,_arrayElementSeparator,
                    _nullValue, _columnsByName, _anyPropertyName, _maxColumns);
    }

    public CsvSchema withoutQuoteChar() {
        return (_quoteChar == -1) ? this :
            new CsvSchema(_columns, _features,
                    getColumnSeparatorString(), -1, _escapeChar, _lineSeparator, _arrayElementSeparator,
                    _nullValue, _columnsByName, _anyPropertyName, _maxColumns);
    }

    public CsvSchema withEscapeChar(char c) {
        return (_escapeChar == c) ? this
                : new CsvSchema(_columns, _features,
                        getColumnSeparatorString(), _quoteChar, c, _lineSeparator, _arrayElementSeparator,
                        _nullValue, _columnsByName, _anyPropertyName, _maxColumns);
    }

    public CsvSchema withoutEscapeChar() {
        return (_escapeChar == -1) ? this
                : new CsvSchema(_columns, _features,
                        getColumnSeparatorString(), _quoteChar, -1, _lineSeparator, _arrayElementSeparator,
                        _nullValue, _columnsByName, _anyPropertyName, _maxColumns);
    }

    /**
     * @since 2.7
     */
    public CsvSchema withArrayElementSeparator(String separator) {
        String sep = separator == null ? "" : separator;
        return (_arrayElementSeparator.equals(sep)) ? this : new CsvSchema(_columns, _features,
            getColumnSeparatorString(), _quoteChar, _escapeChar, _lineSeparator, separator,
            _nullValue, _columnsByName, _anyPropertyName, _maxColumns);
    }


    /**
     * @since 2.5
     */
    public CsvSchema withoutArrayElementSeparator() {
        return (_arrayElementSeparator.isEmpty()) ? this
                : new CsvSchema(_columns, _features,
                        getColumnSeparatorString(), _quoteChar, _escapeChar, _lineSeparator, "",
                        _nullValue, _columnsByName, _anyPropertyName, _maxColumns);
    }
    
    public CsvSchema withLineSeparator(String sep) {
        return new CsvSchema(_columns, _features,
                getColumnSeparatorString(), _quoteChar, _escapeChar, sep.toCharArray(),
                _arrayElementSeparator, _nullValue, _columnsByName, _anyPropertyName, _maxColumns);
    }

    /**
     * @since 2.5
     */
    public CsvSchema withNullValue(String nvl) {
        return new CsvSchema(_columns, _features,
                getColumnSeparatorString(), _quoteChar, _escapeChar, _lineSeparator,
                _arrayElementSeparator,
                (nvl == null) ? null : nvl.toCharArray(),
                _columnsByName, _anyPropertyName, _maxColumns);
    }

    public CsvSchema withoutColumns() {
        return new CsvSchema(NO_COLUMNS, _features,
                getColumnSeparatorString(), _quoteChar, _escapeChar, _lineSeparator, _arrayElementSeparator,
                _nullValue, _columnsByName, _anyPropertyName, _maxColumns);
    }

    /**
     * Mutant factory method that will try to combine columns of this schema with those
     * from `toAppend`, starting with columns of this instance, and ignoring
     * duplicates (if any) from argument `toAppend`.
     * All settings aside from column sets are copied from `this` instance.
     *<p>
     * As with all `withXxx()` methods this method never modifies `this` but either
     * returns it unmodified (if no new columns found from `toAppend`), or constructs
     * a new instance and returns that.
     *
     * @return Either this schema (if nothing changed), or newly constructed {@link CsvSchema}
     *  with appended columns.
     *
     * @since 2.9
     */
    public CsvSchema withColumnsFrom(CsvSchema toAppend) {
        int addCount = toAppend.size();
        if (addCount == 0) {
            return this;
        }
        Builder b = rebuild();
        for (int i = 0; i < addCount; ++i) {
            Column col = toAppend.column(i);
            if (column(col.getName()) == null) {
                b.addColumn(col);
            }
        }
        return b.build();
    }

    /**
     * Mutant factory method that will try to replace specified column with
     * changed definition (but same name), leaving other columns as-is.
     *<p>
     * As with all `withXxx()` methods this method never modifies `this` but either
     * returns it unmodified (if no change to column), or constructs
     * a new schema instance and returns that.
     *
     * @param columnName Name of column to replace
     * @param transformer Transformation to apply to the column
     *
     * @return Either this schema (if column did not change), or newly constructed {@link CsvSchema}
     *  with changed column
     *
     * @since 2.18
     */
    public CsvSchema withColumn(String columnName, UnaryOperator<Column> transformer) {
        Column old = column(columnName);
        if (old == null) {
            throw new IllegalArgumentException("No column '"+columnName+"' in CsvSchema (known columns: "
                    +getColumnNames()+")");
        }
        Column newColumn = transformer.apply(old);
        if (newColumn == old) {
            return this;
        }
        return _withColumn(old.getIndex(), newColumn);
    }

    /**
     * Mutant factory method that will try to replace specified column with
     * changed definition (but same name), leaving other columns as-is.
     *<p>
     * As with all `withXxx()` methods this method never modifies `this` but either
     * returns it unmodified (if no change to column), or constructs
     * a new schema instance and returns that.
     *
     * @param columnIndex Index of column to replace
     * @param transformer Transformation to apply to the column
     *
     * @return Either this schema (if column did not change), or newly constructed {@link CsvSchema}
     *  with changed column
     *
     * @since 2.18
     */
    public CsvSchema withColumn(int columnIndex, UnaryOperator<Column> transformer) {
        if (columnIndex < 0 || columnIndex >= size()) {
            throw new IllegalArgumentException("Illegal index "+columnIndex+"; `CsvSchema` has "+size()+" columns");
        }
        Column old = _columns[columnIndex];
        Column newColumn = transformer.apply(old);
        if (newColumn == old) {
            return this;
        }
        return _withColumn(old.getIndex(), newColumn);
    }

    /**
     * @since 2.18
     */
    protected CsvSchema _withColumn(int ix, Column toReplace) {
        Objects.requireNonNull(toReplace);
        if (ix < 0 || ix >= size()) {
            throw new IllegalArgumentException("Illegal index for column '"+toReplace.getName()+"': "
                    +ix+" (column count: "+size()+")");
        }
        return rebuild()
                .replaceColumn(ix, toReplace)
                .build();
    }

    /**
     * @since 2.7
     */
    public CsvSchema withAnyPropertyName(String name) {
        return new CsvSchema(_columns, _features,
                getColumnSeparatorString(), _quoteChar, _escapeChar, _lineSeparator, _arrayElementSeparator,
                _nullValue, _columnsByName, name, _maxColumns);
    }

    /**
     * Mutant factory method for constructing a schema that enforces the given
     * upper bound on the number of columns a header line read from input may
     * define. When the column count comes from the header line, this also bounds
     * the per-row null expansion done when
     * {@link CsvReadFeature#INSERT_NULLS_FOR_MISSING_COLUMNS} is enabled.
     *<p>
     * The limit is only checked while reading a header line, when the schema
     * is built from it (empty schema, or column reordering enabled) or the
     * header is skipped (schema has columns, no reordering). It is not checked
     * with {@link #withStrictHeaders(boolean) strict headers}, which require the
     * header to match the schema's columns exactly. It does not restrict
     * columns defined explicitly in the schema itself (nor the nulls inserted
     * for them): if the schema defines more columns than the limit, a header
     * line may have as many columns as the schema defines.
     *
     * @param max Maximum number of header columns to allow; must be at least 1.
     *   Defaults to {@link #DEFAULT_MAX_COLUMNS} ({@value #DEFAULT_MAX_COLUMNS}).
     *
     * @since 3.1.10
     */
    public CsvSchema withMaxColumns(int max) {
        if (max < 1) {
            throw new IllegalArgumentException("Illegal maxColumns value ("+max+"), must be at least 1");
        }
        return (max == _maxColumns) ? this :
            new CsvSchema(_columns, _features,
                    getColumnSeparatorString(), _quoteChar, _escapeChar, _lineSeparator, _arrayElementSeparator,
                    _nullValue, _columnsByName, _anyPropertyName, max);
    }
    
    /**
     * Mutant factory method that will construct a new instance in which columns
     * are sorted based on names given as argument. Columns not listed in argument
     * will be sorted after those within list, using existing ordering.
     *<p>
     * For example, schema that has columns:
     *<pre>"a", "d", "c", "b"
     *</pre>
     * ordered with <code>schema.sortedBy("a", "b");</code>
     * would result instance that columns in order:
     *<pre>"a", "b", "d", "c"
     *</pre>
     * 
     * @since 2.4
     */
    public CsvSchema sortedBy(String... columnNames)
    {
        LinkedHashMap<String,Column> map = new LinkedHashMap<>();
        for (String colName : columnNames) {
            Column col = _columnsByName.get(colName);
            if (col != null) {
                map.put(col.getName(), col);
            }
        }
        for (Column col : _columns) {
            map.put(col.getName(), col);
        }
        return new CsvSchema(this, map.values().toArray(new Column[map.size()]));
    }

    /**
     * Mutant factory method that will construct a new instance in which columns
     * are sorted using given {@link Comparator} over column names.
     * 
     * @since 2.4
     */
    public CsvSchema sortedBy(Comparator<String> cmp) {
        TreeMap<String,Column> map = new TreeMap<>(cmp);
        for (Column col : _columns) {
            map.put(col.getName(), col);
        }
        return new CsvSchema(this, map.values().toArray(new Column[map.size()]));
    }
    
    /*
    /**********************************************************************
    /* Public API, FormatSchema
    /**********************************************************************
     */

    @Override
    public String getSchemaType() {
        return "CSV";
    }

    /*
    /**********************************************************************
    /* Public API, extended, properties
    /**********************************************************************
     */

    public boolean usesHeader() { return (_features & ENCODING_FEATURE_USE_HEADER) != 0; }

    /**
     * Whether column reordering from the CSV header line is enabled.
     *
     * @see #withColumnReordering(boolean)
     * @since 2.7
     */
    public boolean reordersColumns() { return (_features & ENCODING_FEATURE_REORDER_COLUMNS) != 0; }
    public boolean skipsFirstDataRow() { return (_features & ENCODING_FEATURE_SKIP_FIRST_DATA_ROW) != 0; }
    public boolean allowsComments() { return (_features & ENCODING_FEATURE_ALLOW_COMMENTS) != 0; }
    public boolean strictHeaders() { return (_features & ENCODING_FEATURE_STRICT_HEADERS) != 0; }

    /**
     * @return First character of the column separator
     *
     * @deprecated Since 3.4 use {@link #getColumnSeparatorString()} instead: separator
     *   may have more than one character
     */
    @Deprecated // since 3.4
    public char getColumnSeparator() { return _columnSeparator; }

    /**
     * @return Full column separator, of one or more characters
     *   (see {@link #withColumnSeparator(String)}).
     *
     * @since 3.4
     */
    public String getColumnSeparatorString() {
        // `null` only if deserialized from a schema written by a pre-3.4 version,
        // where separator was always a single character
        return (_columnSeparatorString == null)
                ? String.valueOf(_columnSeparator) : _columnSeparatorString;
    }

    public String getArrayElementSeparator() { return _arrayElementSeparator; }
    public int getQuoteChar() { return _quoteChar; }
    public int getEscapeChar() { return _escapeChar; }

    public char[] getLineSeparator() { return _lineSeparator; }

    /**
     * @return Null value defined, as char array, if one is defined to be recognized; Java null
     *    if not.
     * 
     * @since 2.5
     */
    public char[] getNullValue() { return _nullValue; }

    /**
     * Same as {@link #getNullValue()} except that undefined null value (one that remains as <code>null</code>,
     * or explicitly set as such) will be returned as empty <code>char[]</code>
     *
     * @since 2.6
     */
    public char[] getNullValueOrEmpty() {
        if (_nullValue == null) {
            return NO_CHARS;
        }
        return _nullValue;
    }

    /**
     * @since 2.6
     */
    public String getNullValueString() {
        String str = _nullValueAsString;
        if (str == null) {
            if (_nullValue == null) {
                return null;
            }
            str = (_nullValue.length == 0) ? "" : new String(_nullValue);
            _nullValueAsString = str;
        }
        return str;
    }

    public boolean usesQuoteChar() { return _quoteChar >= 0; }
    public boolean usesEscapeChar() { return _escapeChar >= 0; }

    /**
     * @since 2.5
     */
    public boolean hasArrayElementSeparator() { return !_arrayElementSeparator.isEmpty(); }

    /**
     * @since 2.7
     */
    public String getAnyPropertyName() { return _anyPropertyName; }

    /**
     * @return Maximum number of header columns allowed by this schema
     *   (see {@link #withMaxColumns(int)}).
     *   A non-positive value -- only reachable by deserializing a schema written
     *   by a pre-3.1.10 version, where this field did not exist -- is reported as
     *   the {@link #DEFAULT_MAX_COLUMNS default}, preserving pre-3.1.10 behavior.
     *
     * @since 3.1.10
     */
    public int getMaxColumns() {
        return (_maxColumns < 1) ? DEFAULT_MAX_COLUMNS : _maxColumns;
    }

    /*
    /**********************************************************************
    /* Public API, extended; column access
    /**********************************************************************
     */

    @Override
    public Iterator<Column> iterator() {
        return List.of(_columns).iterator();
    }

    /**
     * Accessor for finding out how many columns this schema defines.
     *
     * @return Number of columns this schema defines
     */
    public int size() { return _columns.length; }

    /**
     * Accessor for column at specified index (0-based); index having to be within
     *<pre>
     *    0 &lt;= index &lt; size()
     *</pre>
     */
    public Column column(int index) {
        return _columns[index];
    }

    /**
     * Method for finding index of a named column within this schema.
     *
     * @param name Name of column to find
     * @return Index of the specified column, if one exists; {@code -1} if not
     *
     * @since 2.18
     */
    public int columnIndex(String name) {
        Column col = column(name);
        return (col == null) ? -1 : col.getIndex();
    }

    /**
     * @since 2.6
     */
    public String columnName(int index) {
        return _columns[index].getName();
    }
    
    public Column column(String name) {
        return _columnsByName.get(name);
    }

    /**
     * Case-insensitive variant of {@link #column(String)}: looks up a column
     * by name, ignoring case differences.
     *
     * @param name Column name to look up (case-insensitive)
     * @return Column with matching name, or {@code null} if not found
     *
     * @since 3.2
     */
    public Column columnIgnoreCase(String name) {
        // Try exact match first for efficiency
        Column col = _columnsByName.get(name);
        if (col != null) {
            return col;
        }
        for (Column c : _columns) {
            if (c.getName().equalsIgnoreCase(name)) {
                return c;
            }
        }
        return null;
    }

    /**
     * Optimized variant where a hint is given as to likely index of the column
     * name.
     *
     * @since 2.6
     */
    public Column column(String name, int probableIndex) {
        if (probableIndex < _columns.length) {
            Column col = _columns[probableIndex];
            if (col.hasName(name)) {
                return col;
            }
        }
        return _columnsByName.get(name);
    }

    /**
     * Accessor for getting names of included columns, in the order they are
     * included in the schema.
     *
     * @since 2.14
     */
    public List<String> getColumnNames() {
        return (List<String>) getColumnNames(new ArrayList<String>(_columns.length));
    }

    /**
     * Accessor for getting names of included columns, added in given
     * {@code Collection}.
     *
     * @since 2.14
     */
    public Collection<String> getColumnNames(Collection<String> names) {
        final int len = _columns.length;
        for (int i = 0; i < len; ++i) {
            names.add(_columns[i].getName());
        }
        return names;
    }

    /**
     * Method for getting description of column definitions in
     * developer-readable form
     */
    public String getColumnDesc()
    {
        StringBuilder sb = new StringBuilder(100);
        sb.append('[');
        for (Column col : _columns) {
            if (sb.length() > 1) {
                sb.append(',');
            }
            sb.append('"');
            sb.append(col.getName());
            sb.append('"');
        }
        sb.append(']');
        return sb.toString();
    }

    /*
    /**********************************************************************
    /* Other overrides
    /**********************************************************************
     */

    @Override
    public String toString()
    {
        StringBuilder sb = new StringBuilder(150);
        sb.append("[CsvSchema: ")
            .append("columns=[");
        boolean first = true;
        for (Column col : _columns) {
            if (first) {
                first = false;
            } else {
                sb.append(',');
            }
            sb.append('"');
            sb.append(col.getName());
            sb.append("\"/");
            sb.append(col.getType());
        }
        sb.append(']');
        sb.append(", header? ").append(usesHeader());
        sb.append(", skipFirst? ").append(skipsFirstDataRow());
        sb.append(", comments? ").append(allowsComments());
        sb.append(", columnSeparator='").append(getColumnSeparatorString()).append("'");
        sb.append(", maxColumns=").append(getMaxColumns());
        sb.append(", any-properties? ");
        String anyProp = getAnyPropertyName();
        if (anyProp == null) {
            sb.append("N/A");
        } else {
            sb.append("as '").append(anyProp).append("'");
        }
        
        sb.append(']');
        return sb.toString();
    }

    /*
    /**********************************************************************
    /* Helper methods
    /**********************************************************************
     */

    // @since 3.4
    private static String _validColumnSeparator(String sep) {
        if (sep == null || sep.isEmpty()) {
            throw new IllegalArgumentException("Column separator must not be null or empty");
        }
        return sep;
    }

    protected static String _validArrayElementSeparator(String sep) {
        if (sep == null || sep.isEmpty()) {
            return NO_ARRAY_ELEMENT_SEPARATOR;
        }
        return sep;
    }
}
