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
     */
    private static class Scope {
        /**
         * Property names already emitted for this Object, or {@code null} if this
         * is an Array.
         */
        public final Set<String> names;

        /**
         * Whether the next scalar emitted at this level is a property name; always
         * {@code false} for an Array.
         */
        public boolean expectName;

        public Scope(boolean isObject) {
            names = isObject ? new HashSet<>() : null;
            expectName = isObject;
        }
    }

    /**
     *  the maximum number of events that can be replayed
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
     */
    public static final int MAX_REFS = 9999;

    /**
     * Remembers when a merge has been started in order to skip the corresponding
     * sequence end which needs to be excluded
     */
    private final ArrayDeque<Integer> mergeStack = new ArrayDeque<>();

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
     * While an entry of a merged Object is being dropped, the number of Objects and
     * Arrays of its value that are still open; {@code -1} when nothing is dropped.
     *
     * @since 3.4
     */
    private int mergeSkipDepth = -1;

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
     * @param ownsReader Whether {@code reader} was constructed by Jackson (and hence must
     *    always be closed), or provided by the caller
     *
     * @since 3.4
     */
    public YAMLAnchorReplayingParser(ObjectReadContext readCtxt, IOContext ioCtxt,
                      int streamReadFeatures, int formatFeatures,
                      LoadSettings loadSettings, Reader reader, boolean ownsReader) {
        super(readCtxt, ioCtxt, streamReadFeatures, formatFeatures, loadSettings, reader, ownsReader);
    }

    private void finishContext(AnchorContext context) throws StreamConstraintsException {
        if (referencedObjects.size() >= MAX_REFS) {
            throw constraintsException("too many references in the document",
                    referencedObjects.size() + 1, MAX_REFS, "MAX_REFS");
        }
        referencedObjects.put(context.anchor, context.events);
        if (!tokenStack.isEmpty()) {
            List<Event> events = tokenStack.peek().events;
            if (events.size() + context.events.size() > MAX_EVENTS) {
                throw constraintsException("too many events to replay",
                        events.size() + context.events.size(), MAX_EVENTS, "MAX_EVENTS");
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
                    return null;
                }
            }
        }
        if (mergeSkipDepth >= 0) { // dropping the rest of a merged entry
            if (event instanceof CollectionStartEvent) {
                ++mergeSkipDepth;
            } else if (event instanceof CollectionEndEvent) {
                if (--mergeSkipDepth == 0) { // value complete
                    mergeSkipDepth = -1;
                }
            } else if (mergeSkipDepth == 0) { // scalar value: entry complete
                mergeSkipDepth = -1;
            }
            return null;
        }
        // Merge key precedence: an entry taken from the merged Object must not replace
        // one the merging Object defines itself, no matter where `<<` sits in it.
        // Entries defined after `<<` win by being emitted later; entries defined before
        // it are protected here.
        if (!mergeStack.isEmpty()
                && (event instanceof ScalarEvent scalar)
                && (globalDepth == mergeStack.peek())) {
            Scope scope = scopeStack.peek();
            if ((scope != null) && (scope.names != null) && scope.expectName
                    && scope.names.contains(scalar.getValue())) {
                mergeSkipDepth = 0; // and drop its value as well
                return null;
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
            scopeStack.push(new Scope(false));
        } else if (event instanceof CollectionEndEvent) {
            scopeStack.poll();
            valueEmitted();
        } else if (event instanceof ScalarEvent scalar) {
            Scope scope = scopeStack.peek();
            if ((scope != null) && (scope.names != null) && scope.expectName) {
                scope.names.add(scalar.getValue());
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
	    if (context.events.size() >= MAX_EVENTS) {
	        throw constraintsException("too many events to replay",
	                context.events.size() + 1, MAX_EVENTS, "MAX_EVENTS");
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
        return nextEvent(true);
    }

    /**
     * @param recordEvents Whether the event returned is part of the stream handed to
     *    the caller, and so has to be recorded for enclosing anchors and counted
     *    towards merge key precedence; {@code false} only for the lookahead of a
     *    {@code <<} key, whose Object start event the caller of that lookahead drops
     *
     * @since 3.1.1
     */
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
                        trackEmitted(event);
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

            if (event instanceof AliasEvent alias) {
                List<Event> events = referencedObjects.get(alias.getAlias().getValue());
                if (events != null) {
                    if (refEvents.size() + events.size() > MAX_EVENTS) {
                        throw constraintsException("too many events to replay",
                                refEvents.size() + events.size(), MAX_EVENTS, "MAX_EVENTS");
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
                    if (recordEvents) {
                        trackEmitted(event);
                    }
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
                        // and then continue with the first event of the merged map
                        continue;
                    }
                    _reportError("found field '<<' but value isn't a map");
                }
            }

            if (recordEvents) {
                trackEmitted(event);
                recordEvent(event);
            }
            return event;
        }
    }

    /**
     * Builds exception for one of the {@code MAX_xxx} limits of this class, including both
     * the count that tripped it and the limit itself (limits are constants, not settings,
     * so the constant is named to make it discoverable).
     */
    private StreamConstraintsException constraintsException(String problem,
            int count, int maxAllowed, String constantName)
    {
        return new StreamConstraintsException(String.format(
                "%s: %d exceeds the maximum allowed (%d, from `%s.%s`)",
                problem, count, maxAllowed,
                YAMLAnchorReplayingParser.class.getSimpleName(), constantName));
    }
}
