package tools.jackson.dataformat.javaprop;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import tools.jackson.core.*;
import tools.jackson.core.base.GeneratorBase;
import tools.jackson.core.io.IOContext;
import tools.jackson.core.io.NumberOutput;
import tools.jackson.core.util.JacksonFeatureSet;

import tools.jackson.dataformat.javaprop.io.JPropWriteContext;
import tools.jackson.dataformat.javaprop.util.Markers;

public abstract class JavaPropsGenerator
    extends GeneratorBase
{
    // As an optimization we try coalescing short writes into
    // buffer; but pass longer directly.
    protected final static int SHORT_WRITE = 100;

    /*
    /**********************************************************************
    /* Configuration
    /**********************************************************************
     */

    /**
     * Definition of mapping of logically structured property names into actual
     * flattened property names.
     */
    protected final JavaPropsSchema _schema;

    /*
    /**********************************************************************
    /* Output state
    /**********************************************************************
     */

    /**
     * Current context, in form we can use it (GeneratorBase has
     * untyped reference; left as null)
     */
    protected JPropWriteContext _streamWriteContext;

    /*
    /**********************************************************************
    /* Output buffering
    /**********************************************************************
     */

    protected final StringBuilder _basePath = new StringBuilder(50);

    protected boolean _headerChecked;

    protected int _indentLength;
    
    /*
    /**********************************************************************
    /* Life-cycle
    /**********************************************************************
     */

    public JavaPropsGenerator(ObjectWriteContext writeCtxt, IOContext ioCtxt,
            int stdFeatures, JavaPropsSchema schema)
    {
        super(writeCtxt, ioCtxt, stdFeatures);
        _streamWriteContext = JPropWriteContext.createRootContext();

        _schema = schema;
        // Indentation to use?
        if (_streamWriteContext.inRoot()) {
            String indent = _schema.lineIndentation();
            _indentLength = (indent == null) ? 0 : indent.length();
            if (_indentLength > 0) {
                _basePath.setLength(0);
                _basePath.append(indent);
                _streamWriteContext = JPropWriteContext.createRootContext(_indentLength);
            }
            // [dataformats-text#100]: Allow use of optional prefix
            final String prefix = _schema.prefix();
            if (prefix != null) {
                _basePath.append(prefix);
            }
        }
    }

    /*
    /**********************************************************************
    /* Versioned
    /**********************************************************************
     */

    @Override
    public Version version() {
        return PackageVersion.VERSION;
    }

    /*
    /**********************************************************************
    /* Overrides: capability introspection methods
    /**********************************************************************
     */

    // Base class impl fine:
    //@Override public boolean canWriteObjectId() { return false; }

    // Base class impl fine:
    //@Override public boolean canWriteTypeId() { return false; }

    // Base class impl fine:
    //@Override public boolean canOmitProperties() { return true; }

    @Override
    public boolean has(StreamWriteCapability capability) {
        return DEFAULT_TEXTUAL_WRITE_CAPABILITIES.isEnabled(capability);
    }

    @Override
    public JacksonFeatureSet<StreamWriteCapability> streamWriteCapabilities() {
        return DEFAULT_TEXTUAL_WRITE_CAPABILITIES;
    }

    /*
    /**********************************************************************
    /* Overrides: output state handling methods
    /**********************************************************************
     */

    @Override
    public TokenStreamContext streamWriteContext() {
        return _streamWriteContext;
    }

    @Override
    public Object currentValue() {
        return _streamWriteContext.currentValue();
    }

    @Override
    public void assignCurrentValue(Object v) {
        _streamWriteContext.assignCurrentValue(v);
    }

    /*
    /**********************************************************************
    /* Overrides: configuration
    /**********************************************************************
     */

//    public abstract getOutputTarget()

    // Base impl fine
    /*
    @Override
    public int getOutputBuffered() {
        return -1;
    }
    */

    @Override
    public PrettyPrinter getPrettyPrinter() {
        return null;
    }
    
    @Override
    public FormatSchema getSchema() { return _schema; }

    /*
    /**********************************************************************
    /* Overridden methods; writing property names
    /**********************************************************************
     */

    @Override
    public JsonGenerator writeName(String name) throws JacksonException
    {
        if (!_streamWriteContext.writeName(name)) {
            _reportError("Cannot write a property name, expecting a value");
        }
        // also, may need to output header if this would be first write
        if (!_headerChecked) {
            _headerChecked = true;
            String header = _schema.header();
            if (header != null && !header.isEmpty()) {
                _writeRaw(header);
            }
        }

        // Ok; append to base path at this point.
        // First: ensure possibly preceding property name is removed:
        _streamWriteContext.truncatePath(_basePath);
        if (_basePath.length() > _indentLength) {
            String sep = _schema.pathSeparator();
            if (!sep.isEmpty()) {
                _basePath.append(sep);
            }
        }
        _appendPropertyName(_basePath, _escapePathSeparators(name));
        return this;
    }

    @Override
    public JsonGenerator writePropertyId(long id) throws JacksonException {
        // 15-Aug-2019, tatu: should be improved to avoid String generation
        return writeName(Long.toString(id));
    }

    protected abstract void _appendPropertyName(StringBuilder path, String name);

    /**
     * Helper method for escaping occurrences of the path separator within a
     * property name using {@link JavaPropsSchema#pathSeparatorEscapeChar()},
     * so that {@link tools.jackson.dataformat.javaprop.util.JPropPathSplitter}
     * reads the name back as a single path segment. A separator preceded by
     * {@code n} escape characters is written with {@code 2n+1} escape
     * characters, as the splitter takes an even number of escape characters
     * before a separator as escaping each other, not the separator.
     *<p>
     * Applies to {@link java.util.Properties} output as well, since the escape
     * character is handled when splitting keys, not by {@code Properties.load()}.
     *
     * @param name Property name to escape
     *
     * @return Name with path separators escaped; {@code name} as-is if
     *    escape character is not configured or there is nothing to escape
     *
     * @since 3.4
     */
    protected String _escapePathSeparators(String name)
    {
        final char esc = _schema.pathSeparatorEscapeChar();
        if (esc == 0) {
            return name;
        }
        final String sepStr = _schema.pathSeparator();
        // escaping is only supported for single-character separators
        if (sepStr.length() != 1) {
            return name;
        }
        final char sep = sepStr.charAt(0);
        if (name.indexOf(sep) < 0) {
            return name;
        }
        final int len = name.length();
        StringBuilder sb = new StringBuilder(len + 8);
        int escCount = 0;
        for (int i = 0; i < len; ++i) {
            char c = name.charAt(i);
            if (c == sep) {
                for (int j = 0; j <= escCount; ++j) {
                    sb.append(esc);
                }
                escCount = 0;
            } else if (c == esc) {
                ++escCount;
            } else {
                escCount = 0;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    /**
     * Helper method called when a container value is started for a property, to
     * double up escape characters the property name ends with: path separator
     * appended before names (or indexes) of contained values would otherwise be
     * read as escaped by the trailing escape character.
     *
     * @since 3.4
     */
    protected void _appendTrailingEscapes()
    {
        final char esc = _schema.pathSeparatorEscapeChar();
        if ((esc == 0) || !_streamWriteContext.inObject()
                || (_schema.pathSeparator().length() != 1)) {
            return;
        }
        final String name = _streamWriteContext.currentName();
        int count = 0;
        for (int i = name.length(); (--i >= 0) && (name.charAt(i) == esc); ) {
            ++count;
        }
        if (count > 0) {
            _appendPropertyName(_basePath, String.valueOf(esc).repeat(count));
        }
    }

    /*
    /**********************************************************************
    /* Public API: structural output
    /**********************************************************************
     */

    @Override
    public JsonGenerator writeStartArray() throws JacksonException {
        _verifyValueWrite("start an array");
        // escaping only matters if path separator follows (not index marker)
        if (!_schema.writeIndexUsingMarkers()) {
            _appendTrailingEscapes();
        }
        _streamWriteContext = _streamWriteContext.createChildArrayContext(null,
                _basePath.length());
        streamWriteConstraints().validateNestingDepth(_streamWriteContext.getNestingDepth());
        return this;
    }

    @Override
    public JsonGenerator writeStartArray(Object currValue) throws JacksonException {
        _verifyValueWrite("start an array");
        // escaping only matters if path separator follows (not index marker)
        if (!_schema.writeIndexUsingMarkers()) {
            _appendTrailingEscapes();
        }
        _streamWriteContext = _streamWriteContext.createChildArrayContext(currValue,
                _basePath.length());
        streamWriteConstraints().validateNestingDepth(_streamWriteContext.getNestingDepth());
        return this;
    }
    
    @Override
    public JsonGenerator writeEndArray() throws JacksonException {
        if (!_streamWriteContext.inArray()) {
            _reportError("Current context not an Array but "+_streamWriteContext.typeDesc());
        }
        _streamWriteContext = _streamWriteContext.getParent();
        return this;
    }

    @Override
    public JsonGenerator writeStartObject() throws JacksonException {
        _verifyValueWrite("start an object");
        _appendTrailingEscapes();
        _streamWriteContext = _streamWriteContext.createChildObjectContext(null, _basePath.length());
        streamWriteConstraints().validateNestingDepth(_streamWriteContext.getNestingDepth());
        return this;
    }

    @Override
    public JsonGenerator writeStartObject(Object forValue) throws JacksonException {
        _verifyValueWrite("start an object");
        _appendTrailingEscapes();
        _streamWriteContext = _streamWriteContext.createChildObjectContext(forValue, _basePath.length());
        streamWriteConstraints().validateNestingDepth(_streamWriteContext.getNestingDepth());
        return this;
    }

    @Override
    public JsonGenerator writeEndObject() throws JacksonException
    {
        if (!_streamWriteContext.inObject()) {
            _reportError("Current context not an Ibject but "+_streamWriteContext.typeDesc());
        }
        _streamWriteContext = _streamWriteContext.getParent();
        return this;
    }

    /*
    /**********************************************************************
    /* Output method implementations, textual
    /**********************************************************************
     */

    @Override
    public JsonGenerator writeString(String text) throws JacksonException
    {
        if (text == null) {
            return writeNull();
        }
        _verifyValueWrite("write String value");
        _writeEscapedEntry(text);
        return this;
    }

    @Override
    public JsonGenerator writeString(char[] text, int offset, int len)
        throws JacksonException
    {
        _verifyValueWrite("write String value");
        _writeEscapedEntry(text, offset, len);
        return this;
    }

    @Override
    public JsonGenerator writeRawUTF8String(byte[] text, int offset, int len)throws JacksonException
    {
        return _reportUnsupportedOperation();
    }

    @Override
    public JsonGenerator writeUTF8String(byte[] text, int offset, int len) throws JacksonException
    {
        return writeString(new String(text, offset, len, StandardCharsets.UTF_8));
    }

    /*
    /**********************************************************************
    /* Output method implementations, unprocessed ("raw")
    /**********************************************************************
     */

    @Override
    public JsonGenerator writeRaw(String text) throws JacksonException {
        _writeRaw(text);
        return this;
    }

    @Override
    public JsonGenerator writeRaw(String text, int offset, int len) throws JacksonException {
        _writeRaw(text.substring(offset, offset+len));
        return this;
    }

    @Override
    public JsonGenerator writeRaw(char[] text, int offset, int len) throws JacksonException {
        _writeRaw(text, offset, len);
        return this;
    }

    @Override
    public JsonGenerator writeRaw(char c) throws JacksonException {
        _writeRaw(c);
        return this;
    }

    @Override
    public JsonGenerator writeRaw(SerializableString text) throws JacksonException {
        writeRaw(text.toString());
        return this;
    }

    /*
    /**********************************************************************
    /* Output method implementations, base64-encoded binary
    /**********************************************************************
     */
    
    @Override
    public JsonGenerator writeBinary(Base64Variant b64variant, byte[] data, int offset, int len)
        throws JacksonException
    {
        if (data == null) {
            return writeNull();
        }
        _verifyValueWrite("write Binary value");
        // ok, better just Base64 encode as a String...
        if (offset > 0 || (offset+len) != data.length) {
            data = Arrays.copyOfRange(data, offset, offset+len);
        }
        String encoded = b64variant.encode(data);
        _writeEscapedEntry(encoded);
        return this;
    }

    /*
    /**********************************************************************
    /* Output method implementations, scalars
    /**********************************************************************
     */

    @Override
    public JsonGenerator writeBoolean(boolean state) throws JacksonException
    {
        _verifyValueWrite("write boolean value");
        _writeUnescapedEntry(state ? "true" : "false");
        return this;
    }

    @Override
    public JsonGenerator writeNumber(short v) throws JacksonException {
        return writeNumber((int) v);
    }

    @Override
    public JsonGenerator writeNumber(int i) throws JacksonException
    {
        _verifyValueWrite("write number");
        _writeUnescapedEntry(i);
        return this;
    }

    @Override
    public JsonGenerator writeNumber(long l) throws JacksonException
    {
        _verifyValueWrite("write number");
        _writeUnescapedEntry(l);
        return this;
    }

    @Override
    public JsonGenerator writeNumber(BigInteger v) throws JacksonException
    {
        if (v == null) {
            return writeNull();
        }
        _verifyValueWrite("write number");
        _writeUnescapedEntry(v.toString());
        return this;
    }
    
    @Override
    public JsonGenerator writeNumber(double d) throws JacksonException
    {
        _verifyValueWrite("write number");
        _writeUnescapedEntry(d);
        return this;
    }    

    @Override
    public JsonGenerator writeNumber(float f) throws JacksonException
    {
        _verifyValueWrite("write number");
        _writeUnescapedEntry(f);
        return this;
    }

    @Override
    public JsonGenerator writeNumber(BigDecimal dec) throws JacksonException
    {
        if (dec == null) {
            return writeNull();
        }
        _verifyValueWrite("write number");
        String str = isEnabled(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN) ? dec.toPlainString() : dec.toString();
        _writeUnescapedEntry(str);
        return this;
    }

    @Override
    public JsonGenerator writeNumber(String encodedValue) throws JacksonException
    {
        if (encodedValue == null) {
            return writeNull();
        }
        _verifyValueWrite("write number");
        _writeUnescapedEntry(encodedValue);
        return this;
    }

    @Override
    public JsonGenerator writeNull() throws JacksonException
    {
        _verifyValueWrite("write null value");
        _writeUnescapedEntry("");
        return this;
    }

    /*
    /**********************************************************************
    /* Implementations for methods from base class
    /**********************************************************************
     */

//    protected void _releaseBuffers()

//    protected void _flushBuffer() throws JacksonException

    @Override
    protected void _verifyValueWrite(String typeMsg) throws JacksonException
    {
        // first, check that name/value cadence works
        if (!_streamWriteContext.writeValue()) {
            _reportError("Cannot "+typeMsg+", expecting a property name");
        }
        // and if so, update path if we are in array
        if (_streamWriteContext.inArray()) {
            // remove possible path remnants from an earlier sibling
            _streamWriteContext.truncatePath(_basePath);
            int ix = _streamWriteContext.getCurrentIndex() + _schema.firstArrayOffset();
            if (_schema.writeIndexUsingMarkers()) {
                Markers m = _schema.indexMarker();
                // no leading path separator, if using enclosed indexes
                _basePath.append(m.getStart());
                _basePath.append(ix);
                _basePath.append(m.getEnd());
            } else {
                // leading path separator, if using "simple" index markers
                if (_basePath.length() > 0) {
                    String sep = _schema.pathSeparator();
                    if (!sep.isEmpty()) {
                        _basePath.append(sep);
                    }
                }
                _basePath.append(ix);
            }
        }
    }

    /*
    /**********************************************************************
    /* Abstract methods for sub-classes
    /**********************************************************************
     */
    
    protected abstract void _writeEscapedEntry(String value) throws JacksonException;

    protected abstract void _writeEscapedEntry(char[] text, int offset, int len) throws JacksonException;

    protected abstract void _writeUnescapedEntry(String value) throws JacksonException;

    /**
     * Default implementations for numeric entries go through {@code String}
     * representation; sub-classes with direct access to an output buffer
     * may override to write digits without intermediate {@code String}.
     *
     * @since 3.3
     */
    protected void _writeUnescapedEntry(int value) throws JacksonException {
        _writeUnescapedEntry(Integer.toString(value));
    }

    /**
     * @since 3.3
     */
    protected void _writeUnescapedEntry(long value) throws JacksonException {
        _writeUnescapedEntry(Long.toString(value));
    }

    /**
     * @since 3.3
     */
    protected void _writeUnescapedEntry(double value) throws JacksonException {
        _writeUnescapedEntry(NumberOutput.toString(value,
                isEnabled(StreamWriteFeature.USE_FAST_DOUBLE_WRITER)));
    }

    /**
     * @since 3.3
     */
    protected void _writeUnescapedEntry(float value) throws JacksonException {
        _writeUnescapedEntry(NumberOutput.toString(value,
                isEnabled(StreamWriteFeature.USE_FAST_DOUBLE_WRITER)));
    }

    protected abstract void _writeRaw(char c) throws JacksonException;
    protected abstract void _writeRaw(String text) throws JacksonException;
    protected abstract void _writeRaw(StringBuilder text) throws JacksonException;
    protected abstract void _writeRaw(char[] text, int offset, int len) throws JacksonException;
    
}
