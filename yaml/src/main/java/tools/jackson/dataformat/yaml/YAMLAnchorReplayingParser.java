package tools.jackson.dataformat.yaml;

import java.io.Reader;

import java.util.*;

import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.common.Anchor;
import org.snakeyaml.engine.v2.events.*;

import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.io.IOContext;
import tools.jackson.core.util.BufferRecycler;

/**
 * A parser that remembers the events of anchored parts in yaml and repeats them
 * to inline these parts when an alias if found instead of only returning an alias.
 * <p>
 * Note: this overwrites the nextEvent() since the base {@code super.nextToken()}
 * manages too much state, and it seems to be much simpler to re-emit the events.
 *
 * @since 2.19 / 3.1
 */
public class YAMLAnchorReplayingParser extends YAMLParser
{
    private static class AnchorContext {
        public final String anchor;
        public final List<Event> events = new ArrayList<>();
        public int depth = 1;

        public AnchorContext(String anchor) {
            this.anchor = anchor;
        }
    }

    /**
     * State of one Object or Array that has been started, but not yet ended, in the
     * event stream handed to the caller; needed to apply merge key precedence
     * (see {@link #filterEvent}).
     *
     * @since 3.4
     */
    private static class Scope {
        /**
         * Shared by all Arrays: their state never changes.
         */
        public static final Scope ARRAY = new Scope(false);

        /**
         * Property names already emitted for this Object, each mapped to the number of
         * names that preceded it, or {@code null} if this is an Array. The position is
         * what tells a name the Object defined itself from one that a merge added
         * (see {@link #mergeNameCounts}).
         */
        public final Map<String, Integer> names;

        /**
         * Whether the next scalar emitted at this level is a property name; always
         * {@code false} for an Array.
         */
        public boolean expectName;

        public Scope(boolean isObject) {
            names = isObject ? new HashMap<>() : null;
            expectName = isObject;
        }
    }

    /**
     *  the maximum number of events that can be replayed
     *<p>
     * Since 3.1.11 this is the default: limit can be changed with
     * {@link YAMLAnchorReplayingFactoryBuilder#maxEvents(int)}.
     */
    public static final int MAX_EVENTS = 9999;

    /**
     * the maximum limit of anchors to remember
     *
     * @deprecated Since 2.21.6 / 3.1.6 not used for anything: this counted anchors nested inside
     *   each other, and since every such anchor is an open collection, the (configurable)
     *   {@link tools.jackson.core.StreamReadConstraints#getMaxNestingDepth()} is
     *   always reached first.
     */
    @Deprecated
    public static final int MAX_ANCHORS = 9999;

    /**
     * the maximum limit of merges to follow
     *
     * @deprecated Since 2.21.6 / 3.1.6 not used for anything: nesting of merge keys is limited by
     *   {@link tools.jackson.core.StreamReadConstraints#getMaxNestingDepth()},
     *   which is both configurable and reached first (merge nesting can never exceed
     *   the nesting depth of the document it occurs in).
     */
    @Deprecated
    public static final int MAX_MERGES = 9999;

    /**
     * the maximum limit of references to remember
     *<p>
     * Since 3.1.11 this is the default: limit can be changed with
     * {@link YAMLAnchorReplayingFactoryBuilder#maxRefs(int)}.
     */
    public static final int MAX_REFS = 9999;

    /**
     * the maximum total number of events to add by replaying aliases, within a single
     * document: {@link #MAX_EVENTS} only limits what a single alias replays, so without
     * this a small document could replay a large anchor any number of times
     * ("billion laughs" expansion).
     * Only the expansion counts, that is, events replayed beyond the one that the alias
     * itself stands for: an alias to a scalar adds nothing.
     * Counted separately for each document of a multi-document stream: anchors do not
     * carry over from one document to the next either, so every document has to
     * define the anchors it replays.
     *<p>
     * Since 3.1.11 this is the default: limit can be changed with
     * {@link YAMLAnchorReplayingFactoryBuilder#maxReplayedEvents(int)}.
     *
     * @since 2.21.11 / 3.1.11
     */
    public static final int MAX_REPLAYED_EVENTS = 1_000_000;

    /**
     * Remembers when a merge has been started in order to skip the corresponding
     * sequence end which needs to be excluded
     */
    private final ArrayDeque<Integer> mergeStack = new ArrayDeque<>();

    /**
     * For each entry of {@link #mergeStack}, the number of property names the merging
     * Object had emitted when that merge started: only those take precedence over the
     * merged entries. Names added by the merge itself must not, since a merged Object
     * may repeat a name to override an entry of its own merge, and that override is
     * emitted second.
     *
     * @since 3.4
     */
    private final ArrayDeque<Integer> mergeNameCounts = new ArrayDeque<>();

    /**
     * Collects nested anchor definitions
     */
    private final ArrayDeque<AnchorContext> tokenStack = new ArrayDeque<>();

    /**
     * Keeps track of the last sequentially found definition of each anchor
     */
    private final Map<String, List<Event>> referencedObjects = new HashMap<>();

    /**
     * Keeps track of events that have been insert when processing alias
     */
    private final ArrayDeque<Event> refEvents = new ArrayDeque<>();

    /**
     * keeps track of the global depth of nested collections
     */
    private int globalDepth = 0;

    /**
     * Objects and Arrays started but not yet ended in the event stream handed to the
     * caller, innermost first. The Object of a merge key is inlined, so its entries
     * appear here as entries of the Object that merges it.
     *
     * @since 3.4
     */
    private final ArrayDeque<Scope> scopeStack = new ArrayDeque<>();

    /**
     * Whether an entry of a merged Object is being dropped: set when its name is
     * dropped, cleared once its value is complete.
     *
     * @since 3.4
     */
    private boolean skippingMergedEntry;

    /**
     * total number of events added by replaying aliases so far, in the current document
     * (see {@link #MAX_REPLAYED_EVENTS})
     *
     * @since 2.21.11 / 3.1.11
     */
    private int replayedEvents = 0;

    // Limits in effect for this parser (since 3.1.11): `MAX_EVENTS`,
    // `MAX_REFS` and `MAX_REPLAYED_EVENTS` unless configured otherwise
    private final int _maxEvents;
    private final int _maxRefs;
    private final int _maxReplayedEvents;

    /**
     * @deprecated Since 3.3 use
     *   {@link #YAMLAnchorReplayingParser(ObjectReadContext, IOContext, int, int, LoadSettings, Reader, boolean)}
     *   instead
     */
    @Deprecated // since 3.3
    public YAMLAnchorReplayingParser(ObjectReadContext readCtxt, IOContext ioCtxt, BufferRecycler br,
                      int streamReadFeatures, int formatFeatures,
                      LoadSettings loadSettings, Reader reader) {
        this(readCtxt, ioCtxt, streamReadFeatures, formatFeatures, loadSettings, reader, false);
    }

    /**
     * @deprecated Since 3.4 use
     *   {@link #YAMLAnchorReplayingParser(ObjectReadContext, IOContext, int, int, LoadSettings, Reader, boolean)}
     *   instead: {@code BufferRecycler} passed is not used
     */
    @Deprecated // since 3.4
    public YAMLAnchorReplayingParser(ObjectReadContext readCtxt, IOContext ioCtxt, BufferRecycler br,
                      int streamReadFeatures, int formatFeatures,
                      LoadSettings loadSettings, Reader reader, boolean ownsReader) {
        this(readCtxt, ioCtxt, streamReadFeatures, formatFeatures, loadSettings, reader, ownsReader);
    }

    /**
     * Constructor that uses default limits ({@link #MAX_EVENTS}, {@link #MAX_REFS},
     * {@link #MAX_REPLAYED_EVENTS}).
     *
     * @param ownsReader Whether {@code reader} was constructed by Jackson (and hence must
     *    always be closed), or provided by the caller
     *
     * @since 3.4
     */
    public YAMLAnchorReplayingParser(ObjectReadContext readCtxt, IOContext ioCtxt,
                      int streamReadFeatures, int formatFeatures,
                      LoadSettings loadSettings, Reader reader, boolean ownsReader) {
        this(readCtxt, ioCtxt, streamReadFeatures, formatFeatures, loadSettings,
                reader, ownsReader,
                MAX_EVENTS, MAX_REFS, MAX_REPLAYED_EVENTS);
    }

    /**
     * @param maxEvents Maximum number of events that can be replayed for one alias
     *    (default: {@link #MAX_EVENTS})
     * @param maxRefs Maximum number of anchors to remember
     *    (default: {@link #MAX_REFS})
     * @param maxReplayedEvents Maximum total number of events to add by replaying
     *    aliases, within a single document (default: {@link #MAX_REPLAYED_EVENTS})
     *
     * @since 3.1.11
     *
     * @deprecated Since 3.3.2 use
     *   {@link #YAMLAnchorReplayingParser(ObjectReadContext, IOContext, int, int, LoadSettings, Reader, boolean, int, int, int)}
     *   instead
     */
    @Deprecated // since 3.3.2
    public YAMLAnchorReplayingParser(ObjectReadContext readCtxt, IOContext ioCtxt, BufferRecycler br,
            int streamReadFeatures, int formatFeatures,
            LoadSettings loadSettings, Reader reader,
            int maxEvents, int maxRefs, int maxReplayedEvents) {
        this(readCtxt, ioCtxt, streamReadFeatures, formatFeatures, loadSettings,
                reader, false,
                maxEvents, maxRefs, maxReplayedEvents);
    }

    /**
     * @since 3.3.2
     *
     * @deprecated Since 3.4 use
     *   {@link #YAMLAnchorReplayingParser(ObjectReadContext, IOContext, int, int, LoadSettings, Reader, boolean, int, int, int)}
     *   instead: {@code BufferRecycler} passed is not used
     */
    @Deprecated // since 3.4
    public YAMLAnchorReplayingParser(ObjectReadContext readCtxt, IOContext ioCtxt, BufferRecycler br,
            int streamReadFeatures, int formatFeatures,
            LoadSettings loadSettings, Reader reader, boolean ownsReader,
            int maxEvents, int maxRefs, int maxReplayedEvents) {
        this(readCtxt, ioCtxt, streamReadFeatures, formatFeatures, loadSettings,
                reader, ownsReader,
                maxEvents, maxRefs, maxReplayedEvents);
    }

    /**
     * @param ownsReader Whether {@code reader} was constructed by Jackson (and hence must
     *    always be closed), or provided by the caller
     * @param maxEvents Maximum number of events that can be replayed for one alias
     *    (default: {@link #MAX_EVENTS})
     * @param maxRefs Maximum number of anchors to remember
     *    (default: {@link #MAX_REFS})
     * @param maxReplayedEvents Maximum total number of events to add by replaying
     *    aliases, within a single document (default: {@link #MAX_REPLAYED_EVENTS})
     *
     * @since 3.4
     */
    public YAMLAnchorReplayingParser(ObjectReadContext readCtxt, IOContext ioCtxt,
            int streamReadFeatures, int formatFeatures,
            LoadSettings loadSettings, Reader reader, boolean ownsReader,
            int maxEvents, int maxRefs, int maxReplayedEvents) {
        super(readCtxt, ioCtxt, streamReadFeatures, formatFeatures, loadSettings, reader, ownsReader);
        _maxEvents = maxEvents;
        _maxRefs = maxRefs;
        _maxReplayedEvents = maxReplayedEvents;
    }

    private void finishContext(AnchorContext context) throws StreamConstraintsException {
        if (referencedObjects.size() >= _maxRefs) {
            throw constraintsException("too many references in the document",
                    referencedObjects.size() + 1, _maxRefs, "maxRefs");
        }
        referencedObjects.put(context.anchor, context.events);
        if (!tokenStack.isEmpty()) {
            List<Event> events = tokenStack.peek().events;
            if (events.size() + context.events.size() > _maxEvents) {
                throw constraintsException("too many events to replay",
                        events.size() + context.events.size(), _maxEvents, "maxEvents");
            }
            events.addAll(context.events);
        }
    }

    protected Event trackDepth(Event event) {
        if (event instanceof CollectionStartEvent) {
            ++globalDepth;
        } else if (event instanceof CollectionEndEvent) {
            --globalDepth;
        }
        return event;
    }

    protected Event filterEvent(Event event) {
        if (event instanceof MappingEndEvent) {
            if (!mergeStack.isEmpty()) {
                if (mergeStack.peek() > globalDepth) {
                    mergeStack.pop();
                    mergeNameCounts.pop();
                    return null;
                }
            }
        }
        if (skippingMergedEntry) {
            // Value is complete once depth is back at that of the merged entries:
            // at once for a scalar, at the matching end event for an Object or Array
            if (globalDepth == mergeStack.peek()) {
                skippingMergedEntry = false;
            }
            return null;
        }
        // Merge key precedence: an entry taken from the merged Object must not replace
        // one the merging Object defines itself, no matter where `<<` sits in it.
        // Entries defined after `<<` win by being emitted later; entries defined before
        // it are protected here, which is why only names emitted before this merge
        // started count -- a name the merge itself brought in may well come a second
        // time, as the merged Object's own override of what it merged.
        if (!mergeStack.isEmpty()
                && (event instanceof ScalarEvent scalar)
                && (globalDepth == mergeStack.peek())) {
            Scope scope = scopeStack.peek();
            if ((scope != null) && scope.expectName) {
                Integer position = scope.names.get(scalar.getValue());
                if ((position != null) && (position < mergeNameCounts.peek())) {
                    skippingMergedEntry = true; // and drop its value as well
                    return null;
                }
            }
        }
        return event;
    }

    /**
     * Keeps {@link #scopeStack} in step with the events handed to the caller: the
     * property names of each open Object are what merge key precedence is decided on
     * (see {@link #filterEvent}).
     *
     * @since 3.4
     */
    private void trackEmitted(Event event) {
        if (event instanceof MappingStartEvent) {
            scopeStack.push(new Scope(true));
        } else if (event instanceof SequenceStartEvent) {
            scopeStack.push(Scope.ARRAY);
        } else if (event instanceof CollectionEndEvent) {
            scopeStack.poll();
            valueEmitted();
        } else if (event instanceof ScalarEvent scalar) {
            Scope scope = scopeStack.peek();
            if ((scope != null) && scope.expectName) {
                scope.names.putIfAbsent(scalar.getValue(), scope.names.size());
                scope.expectName = false;
            } else {
                valueEmitted();
            }
        }
    }

    /**
     * Called once a value is complete: the enclosing Object, if any, expects a property
     * name next.
     *
     * @since 3.4
     */
    private void valueEmitted() {
        Scope scope = scopeStack.peek();
        if ((scope != null) && (scope.names != null)) {
            scope.expectName = true;
        }
    }

    protected void recordEvent(Event event) {
	    if (tokenStack.isEmpty()) return;
	    AnchorContext context = tokenStack.peek();
	    if (context.events.size() >= _maxEvents) {
	        throw constraintsException("too many events to replay",
	                context.events.size() + 1, _maxEvents, "maxEvents");
	    }
	    context.events.add(event);
	    if (event instanceof CollectionStartEvent) {
	        ++context.depth;
	    } else if (event instanceof CollectionEndEvent) {
	        --context.depth;
	        if (context.depth == 0) {
	            tokenStack.pop();
	            finishContext(context);
	        }
	    }
    }

    @Override
    protected Event nextEvent() {
        // Only events returned from here are handed to the caller (lookahead of `<<`
        // key is not), so this is the one place to track them
        Event event = nextEvent(true);
        if (event != null) {
            trackEmitted(event);
        }
        return event;
    }

    // @since 3.1.1
    protected Event nextEvent(boolean recordEvents) {
        // 2.21.6 / 3.1.6: merge keys used to be followed by recursing into this method,
        //   which let a document with deeply nested `<<` keys exhaust the stack (with
        //   `StackOverflowError`) before any of the limits here was reached. Both the
        //   merge and the alias continuation are tail calls, so loop instead.
        while (true) {
            while (!refEvents.isEmpty()) {
                Event event = filterEvent(trackDepth(refEvents.removeFirst()));
                if (event != null) {
                    if (recordEvents) {
                        recordEvent(event);
                    }
                    return event;
                }
            }

            Event event = null;
            while (event == null) {
                event = trackDepth(super.nextEvent());
                if (event == null) {
                    return null;
                }
                event = filterEvent(event);
            }

            // 3.1.11: [dataformats-text#829] anchors are scoped to the document that
            //   defines them (YAML 1.2, 3.2.2.2), so must not be visible to aliases
            //   of the documents that follow
            if (event instanceof DocumentStartEvent) {
                referencedObjects.clear();
                // ... and so is the budget for replaying them. Relies on anchors being
                // cleared too: if they outlived their document, later documents could
                // keep replaying a big anchor at a few bytes per alias, each with
                // a fresh budget.
                replayedEvents = 0;
                return event;
            }

            if (event instanceof AliasEvent alias) {
                List<Event> events = referencedObjects.get(alias.getAlias().getValue());
                if (events != null) {
                    // only count the expansion: alias itself is replaced by the first
                    // event, so alias to a scalar (single event) is not charged for
                    replayedEvents += events.size() - 1;
                    if (replayedEvents > _maxReplayedEvents) {
                        throw constraintsException("too many events replayed for aliases",
                                replayedEvents, _maxReplayedEvents, "maxReplayedEvents");
                    }
                    if (refEvents.size() + events.size() > _maxEvents) {
                        throw constraintsException("too many events to replay",
                                refEvents.size() + events.size(), _maxEvents, "maxEvents");
                    }
                    refEvents.addAll(events);
                    continue;
                }
                _reportError("invalid alias: " + alias.getAlias());
            }

            if (event instanceof NodeEvent nodeEvent) {
                String anchor = nodeEvent.getAnchor().map(Anchor::getValue).orElse(null);
                if (anchor != null) {
                    AnchorContext context = new AnchorContext(anchor);
                    context.events.add(event);
                    if (event instanceof CollectionStartEvent) {
                        tokenStack.push(context);
                    } else {
                        // directly store it
                        finishContext(context);
                    }
                    // no need to record this event as it was handled above
                    return event;
                }
            }

            if (event instanceof ScalarEvent scalarEvent) {
                if (scalarEvent.getValue().equals("<<")) {
                    // expect next node to be a map
                    // this mapping start event must not be registered by anchors; it is dropped so the contents are merged
                    Event next = nextEvent(false);
                    if (next instanceof MappingStartEvent) {
                        // 2.21.6 / 3.1.6: [dataformats-text#707] the `MappingStartEvent` of a
                        //   merged map is consumed here and its `MappingEndEvent` filtered out,
                        //   so merge nesting never reaches the usual nesting depth accounting
                        //   and has to be validated explicitly. Use `globalDepth`, which counts
                        //   all collection starts of the underlying event stream: structural
                        //   and merge nesting then share one limit.
                        streamReadConstraints().validateNestingDepth(globalDepth);
                        mergeStack.push(globalDepth);
                        Scope scope = scopeStack.peek();
                        mergeNameCounts.push(((scope == null) || (scope.names == null))
                                ? 0 : scope.names.size());
                        // and then continue with the first event of the merged map
                        continue;
                    }
                    _reportError("found field '<<' but value isn't a map");
                }
            }

            if (recordEvents) {
                recordEvent(event);
            }
            return event;
        }
    }

    /**
     * Builds exception for one of the limits of this class, including both the count
     * that tripped it and the limit itself, as well as the
     * {@link YAMLAnchorReplayingFactoryBuilder} method the limit can be changed with.
     */
    private StreamConstraintsException constraintsException(String problem,
            int count, int maxAllowed, String settingName)
    {
        return new StreamConstraintsException(String.format(
                "%s: %d exceeds the maximum allowed (%d, see `%s.%s()`)",
                problem, count, maxAllowed,
                YAMLAnchorReplayingFactoryBuilder.class.getSimpleName(), settingName));
    }
}
