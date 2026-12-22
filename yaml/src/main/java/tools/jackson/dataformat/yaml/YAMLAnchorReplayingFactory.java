package tools.jackson.dataformat.yaml;

import java.io.*;

import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.io.IOContext;

/**
 * A subclass of YAMLFactory with the only purpose to replace the YAMLParser by
 * the YAMLAnchorReplayingParser subclass.
 *<p>
 * Since 3.1.11 limits that the parser applies when expanding aliases can be changed
 * by constructing factory with {@link #builder()}
 * (see {@link YAMLAnchorReplayingFactoryBuilder}).
 *
 * @since 2.19
 */
public class YAMLAnchorReplayingFactory extends YAMLFactory {
    // 3.1.11: changed from 1L since limit settings were added: content serialized
    //   by earlier versions would otherwise be read with all limits as 0
    private static final long serialVersionUID = 2L;

    /**
     * Maximum number of events that {@link YAMLAnchorReplayingParser} replays
     * for one alias.
     *
     * @since 3.1.11
     */
    protected final int _maxEvents;

    /**
     * Maximum number of anchors that {@link YAMLAnchorReplayingParser} remembers.
     *
     * @since 3.1.11
     */
    protected final int _maxRefs;

    /**
     * Maximum total number of events that {@link YAMLAnchorReplayingParser} adds
     * by replaying aliases, within one document.
     *
     * @since 3.1.11
     */
    protected final int _maxReplayedEvents;

    public YAMLAnchorReplayingFactory() {
        super();
        _maxEvents = YAMLAnchorReplayingParser.MAX_EVENTS;
        _maxRefs = YAMLAnchorReplayingParser.MAX_REFS;
        _maxReplayedEvents = YAMLAnchorReplayingParser.MAX_REPLAYED_EVENTS;
    }

    public YAMLAnchorReplayingFactory(YAMLFactory src) {
        super(src);
        // limits only exist for this factory type: defaults when copying from plain one
        if (src instanceof YAMLAnchorReplayingFactory arf) {
            _maxEvents = arf._maxEvents;
            _maxRefs = arf._maxRefs;
            _maxReplayedEvents = arf._maxReplayedEvents;
        } else {
            _maxEvents = YAMLAnchorReplayingParser.MAX_EVENTS;
            _maxRefs = YAMLAnchorReplayingParser.MAX_REFS;
            _maxReplayedEvents = YAMLAnchorReplayingParser.MAX_REPLAYED_EVENTS;
        }
    }

    protected YAMLAnchorReplayingFactory(YAMLAnchorReplayingFactoryBuilder b) {
        super(b);
        _maxEvents = b.maxEvents();
        _maxRefs = b.maxRefs();
        _maxReplayedEvents = b.maxReplayedEvents();
    }

    @Override
    public YAMLAnchorReplayingFactoryBuilder rebuild() {
        return new YAMLAnchorReplayingFactoryBuilder(this);
    }

    /**
     * Main factory method to use for constructing {@link YAMLAnchorReplayingFactory} instances with
     * different configuration; including (since 3.1.11) limits that
     * {@link YAMLAnchorReplayingParser} applies when it expands aliases.
     */
    public static YAMLAnchorReplayingFactoryBuilder builder() {
        return new YAMLAnchorReplayingFactoryBuilder();
    }

    @Override
    public YAMLAnchorReplayingFactory copy() {
        return new YAMLAnchorReplayingFactory(this);
    }

    @Override
    protected Object readResolve() {
        return new YAMLAnchorReplayingFactory(this);
    }

    @Override
    protected YAMLAnchorReplayingParser _createParser(ObjectReadContext readCtxt, IOContext ioCtxt, InputStream in) {
        final int stdFeatures = readCtxt.getStreamReadFeatures(_streamReadFeatures);
        final Reader r = _createReader(in, null, ioCtxt, stdFeatures);
        // [dataformats-text#718]: as with `YAMLFactory`, `UTF8Reader` must always be closed
        return _newParser(readCtxt, ioCtxt, stdFeatures, r, (r instanceof UTF8Reader));
    }

    @Override
    protected YAMLAnchorReplayingParser _createParser(ObjectReadContext readCtxt, IOContext ioCtxt, Reader r) {
        return _newParser(readCtxt, ioCtxt,
                readCtxt.getStreamReadFeatures(_streamReadFeatures), r, false);
    }

    @Override
    protected YAMLAnchorReplayingParser _createParser(ObjectReadContext readCtxt, IOContext ioCtxt,
                                       char[] data, int offset, int len,
                                       boolean recyclable) {
        return _newParser(readCtxt, ioCtxt,
                readCtxt.getStreamReadFeatures(_streamReadFeatures),
                new CharArrayReader(data, offset, len), true);
    }

    @Override
    protected YAMLAnchorReplayingParser _createParser(ObjectReadContext readCtxt, IOContext ioCtxt,
                                       byte[] data, int offset, int len) {
        return _newParser(readCtxt, ioCtxt,
                readCtxt.getStreamReadFeatures(_streamReadFeatures),
                _createReader(data, offset, len, null, ioCtxt), true);
    }

    private YAMLAnchorReplayingParser _newParser(ObjectReadContext readCtxt, IOContext ioCtxt,
            int stdFeatures, Reader r, boolean ownsReader) {
        return new YAMLAnchorReplayingParser(readCtxt, ioCtxt, ioCtxt.bufferRecycler(),
                stdFeatures,
                readCtxt.getFormatReadFeatures(_formatReadFeatures),
                _loadSettings,
                r, ownsReader,
                _maxEvents, _maxRefs, _maxReplayedEvents);
    }
}
