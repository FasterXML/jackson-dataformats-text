package com.fasterxml.jackson.dataformat.yaml;

/**
 * {@link YAMLFactoryBuilder} for constructing {@link YAMLAnchorReplayingFactory}
 * instances: adds settings for the limits that {@link YAMLAnchorReplayingParser}
 * applies when it expands aliases.
 *<p>
 * Note that methods inherited from {@link YAMLFactoryBuilder} return that type,
 * so methods of this class need to be called first when chaining calls:
 *<pre>
 *   YAMLFactory f = YAMLAnchorReplayingFactory.builder()
 *       .maxReplayedEvents(5_000_000)
 *       .enable(YAMLParser.Feature.EMPTY_STRING_AS_NULL)
 *       .build();
 *</pre>
 * ({@code build()} constructs a {@link YAMLAnchorReplayingFactory} either way).
 *
 * @since 2.24
 */
public class YAMLAnchorReplayingFactoryBuilder extends YAMLFactoryBuilder
{
    /**
     * Maximum number of events that can be replayed for one alias, which is also
     * the maximum size of an anchored value; default is
     * {@link YAMLAnchorReplayingParser#MAX_EVENTS}.
     */
    protected int _maxEvents = YAMLAnchorReplayingParser.MAX_EVENTS;

    /**
     * Maximum number of anchors to remember (within one document); default is
     * {@link YAMLAnchorReplayingParser#MAX_REFS}.
     */
    protected int _maxRefs = YAMLAnchorReplayingParser.MAX_REFS;

    /**
     * Maximum total number of events to add by replaying aliases, within one
     * document; default is {@link YAMLAnchorReplayingParser#MAX_REPLAYED_EVENTS}.
     */
    protected int _maxReplayedEvents = YAMLAnchorReplayingParser.MAX_REPLAYED_EVENTS;

    /*
    /**********************************************************
    /* Life cycle
    /**********************************************************
     */

    protected YAMLAnchorReplayingFactoryBuilder() {
        super();
    }

    public YAMLAnchorReplayingFactoryBuilder(YAMLAnchorReplayingFactory base) {
        super(base);
        _maxEvents = base._maxEvents;
        _maxRefs = base._maxRefs;
        _maxReplayedEvents = base._maxReplayedEvents;
    }

    /*
    /**********************************************************
    /* Limits for alias expansion
    /**********************************************************
     */

    /**
     * Method for changing the maximum number of events that can be replayed for
     * one alias: since an anchored value must fit within this limit to be replayed,
     * this is also the maximum size of an anchored value, counted as events (roughly:
     * scalar values and property names, plus start and end of each Object and Array).
     * Default is {@link YAMLAnchorReplayingParser#MAX_EVENTS}.
     *
     * @param max Maximum number of events to allow; must be positive
     *
     * @return This builder instance, to allow chaining
     */
    public YAMLAnchorReplayingFactoryBuilder maxEvents(int max) {
        _maxEvents = _verifyLimit("maxEvents", max, 1);
        return this;
    }

    /**
     * Method for changing the maximum number of anchors to remember, within one
     * document. Default is {@link YAMLAnchorReplayingParser#MAX_REFS}.
     *
     * @param max Maximum number of anchors to allow; must be positive
     *
     * @return This builder instance, to allow chaining
     */
    public YAMLAnchorReplayingFactoryBuilder maxRefs(int max) {
        _maxRefs = _verifyLimit("maxRefs", max, 1);
        return this;
    }

    /**
     * Method for changing the maximum total number of events to add by replaying
     * aliases, within one document: this is what limits how much bigger than its
     * input the expanded content of a document can be. Only events beyond the one
     * that an alias itself stands for are counted, so aliases to scalar values
     * are not limited.
     * Default is {@link YAMLAnchorReplayingParser#MAX_REPLAYED_EVENTS}.
     *
     * @param max Maximum number of events to allow; must not be negative
     *    (0 means that only aliases to scalar values are allowed)
     *
     * @return This builder instance, to allow chaining
     */
    public YAMLAnchorReplayingFactoryBuilder maxReplayedEvents(int max) {
        _maxReplayedEvents = _verifyLimit("maxReplayedEvents", max, 0);
        return this;
    }

    private static int _verifyLimit(String name, int max, int minAllowed) {
        if (max < minAllowed) {
            throw new IllegalArgumentException("Cannot set `"+name+"` to "+max
                    +": must be at least "+minAllowed);
        }
        return max;
    }

    /*
    /**********************************************************
    /* Accessors
    /**********************************************************
     */

    public int maxEvents() { return _maxEvents; }
    public int maxRefs() { return _maxRefs; }
    public int maxReplayedEvents() { return _maxReplayedEvents; }

    @Override
    public YAMLAnchorReplayingFactory build() {
        return new YAMLAnchorReplayingFactory(this);
    }
}
