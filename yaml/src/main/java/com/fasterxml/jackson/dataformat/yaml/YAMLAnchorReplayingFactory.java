package com.fasterxml.jackson.dataformat.yaml;

import java.io.CharArrayReader;
import java.io.InputStream;
import java.io.IOException;
import java.io.Reader;

import com.fasterxml.jackson.core.JsonEncoding;
import com.fasterxml.jackson.core.ObjectCodec;
import com.fasterxml.jackson.core.io.IOContext;

/**
 * A subclass of YAMLFactory with the only purpose to replace the YAMLParser by
 * the YAMLAnchorReplayingParser subclass.
 *<p>
 * Since 2.24 limits that the parser applies when expanding aliases can be changed
 * by constructing factory with {@link #builder()}
 * (see {@link YAMLAnchorReplayingFactoryBuilder}).
 *
 * @since 2.19
 */
public class YAMLAnchorReplayingFactory extends YAMLFactory {
    private static final long serialVersionUID = 1L;

    /**
     * Maximum number of events that {@link YAMLAnchorReplayingParser} replays
     * for one alias.
     *
     * @since 2.24
     */
    protected final int _maxEvents;

    /**
     * Maximum number of anchors that {@link YAMLAnchorReplayingParser} remembers.
     *
     * @since 2.24
     */
    protected final int _maxRefs;

    /**
     * Maximum total number of events that {@link YAMLAnchorReplayingParser} adds
     * by replaying aliases, within one document.
     *
     * @since 2.24
     */
    protected final int _maxReplayedEvents;

    public YAMLAnchorReplayingFactory() {
        this((ObjectCodec) null);
    }

    public YAMLAnchorReplayingFactory(ObjectCodec oc) {
        super(oc);
        _maxEvents = YAMLAnchorReplayingParser.MAX_EVENTS;
        _maxRefs = YAMLAnchorReplayingParser.MAX_REFS;
        _maxReplayedEvents = YAMLAnchorReplayingParser.MAX_REPLAYED_EVENTS;
    }

    public YAMLAnchorReplayingFactory(YAMLFactory src, ObjectCodec oc) {
        super(src, oc);
        if (src instanceof YAMLAnchorReplayingFactory) {
            YAMLAnchorReplayingFactory arf = (YAMLAnchorReplayingFactory) src;
            _maxEvents = arf._maxEvents;
            _maxRefs = arf._maxRefs;
            _maxReplayedEvents = arf._maxReplayedEvents;
        } else {
            _maxEvents = YAMLAnchorReplayingParser.MAX_EVENTS;
            _maxRefs = YAMLAnchorReplayingParser.MAX_REFS;
            _maxReplayedEvents = YAMLAnchorReplayingParser.MAX_REPLAYED_EVENTS;
        }
    }

    protected YAMLAnchorReplayingFactory(YAMLFactoryBuilder b) {
        super(b);
        if (b instanceof YAMLAnchorReplayingFactoryBuilder) {
            YAMLAnchorReplayingFactoryBuilder arb = (YAMLAnchorReplayingFactoryBuilder) b;
            _maxEvents = arb.maxEvents();
            _maxRefs = arb.maxRefs();
            _maxReplayedEvents = arb.maxReplayedEvents();
        } else {
            _maxEvents = YAMLAnchorReplayingParser.MAX_EVENTS;
            _maxRefs = YAMLAnchorReplayingParser.MAX_REFS;
            _maxReplayedEvents = YAMLAnchorReplayingParser.MAX_REPLAYED_EVENTS;
        }
    }

    /**
     * @since 2.24
     */
    @Override
    public YAMLAnchorReplayingFactoryBuilder rebuild() {
        return new YAMLAnchorReplayingFactoryBuilder(this);
    }

    /**
     * Main factory method to use for constructing {@link YAMLAnchorReplayingFactory}
     * instances with different configuration; including limits that
     * {@link YAMLAnchorReplayingParser} applies when it expands aliases.
     *
     * @since 2.24
     */
    public static YAMLAnchorReplayingFactoryBuilder builder() {
        return new YAMLAnchorReplayingFactoryBuilder();
    }

    @Override
    public YAMLAnchorReplayingFactory copy() {
        _checkInvalidCopy(YAMLAnchorReplayingFactory.class);
        return new YAMLAnchorReplayingFactory(this, (ObjectCodec) null);
    }

    @Override
    protected Object readResolve() {
        return new YAMLAnchorReplayingFactory(this, _objectCodec);
    }

    @Override
    protected YAMLParser _createParser(InputStream input, IOContext ctxt) throws IOException {
        return new YAMLAnchorReplayingParser(ctxt, _parserFeatures, _yamlParserFeatures,
                _loaderOptions, _objectCodec,
                _createReader(input, (JsonEncoding) null, ctxt),
                _maxEvents, _maxRefs, _maxReplayedEvents);
    }

    @Override
    protected YAMLParser _createParser(Reader r, IOContext ctxt) throws IOException {
        return new YAMLAnchorReplayingParser(ctxt, _parserFeatures, _yamlParserFeatures,
                _loaderOptions, _objectCodec, r,
                _maxEvents, _maxRefs, _maxReplayedEvents);
    }

    @Override
    protected YAMLParser _createParser(char[] data, int offset, int len, IOContext ctxt, boolean recyclable) throws IOException {
        return new YAMLAnchorReplayingParser(ctxt, _parserFeatures, _yamlParserFeatures,
                _loaderOptions, _objectCodec, new CharArrayReader(data, offset, len),
                _maxEvents, _maxRefs, _maxReplayedEvents);
    }

    @Override
    protected YAMLParser _createParser(byte[] data, int offset, int len, IOContext ctxt) throws IOException {
        return new YAMLAnchorReplayingParser(ctxt, _parserFeatures, _yamlParserFeatures,
                _loaderOptions, _objectCodec, _createReader(data, offset, len, (JsonEncoding) null, ctxt),
                _maxEvents, _maxRefs, _maxReplayedEvents);
    }
}
