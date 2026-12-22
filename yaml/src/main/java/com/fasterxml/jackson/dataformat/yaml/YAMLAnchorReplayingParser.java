package com.fasterxml.jackson.dataformat.yaml;

import java.io.Reader;
import java.io.IOException;

import java.util.*;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.events.*;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.core.ObjectCodec;
import com.fasterxml.jackson.core.exc.StreamConstraintsException;
import com.fasterxml.jackson.core.io.IOContext;

/**
 * A parser that remembers the events of anchored parts in yaml and repeats them
 * to inline these parts when an alias if found instead of only returning an alias.
 *<p>
 * Note: this overwrites the getEvent() since the base `super.nextToken()` manages to much state and
 * it seems to be much simpler to re-emit the events.
 *
 * @since 2.19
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
     *  the maximum number of events that can be replayed
     */
    public static final int MAX_EVENTS = 9999;

    /**
     * the maximum limit of anchors to remember
     *
     * @deprecated Since 2.21.6 not used for anything: this counted anchors nested inside
     *   each other, and since every such anchor is an open collection, the (configurable)
     *   {@link com.fasterxml.jackson.core.StreamReadConstraints#getMaxNestingDepth()} is
     *   always reached first.
     */
    @Deprecated
    public static final int MAX_ANCHORS = 9999;

    /**
     * the maximum limit of merges to follow
     *
     * @deprecated Since 2.21.6 not used for anything: nesting of merge keys is limited by
     *   {@link com.fasterxml.jackson.core.StreamReadConstraints#getMaxNestingDepth()},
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
     * the maximum total number of events to add by replaying aliases, within a single
     * document: {@link #MAX_EVENTS} only limits what a single alias replays, so without
     * this a small document could replay a large anchor any number of times
     * ("billion laughs" expansion).
     * Only the expansion counts, that is, events replayed beyond the one that the alias
     * itself stands for: an alias to a scalar adds nothing.
     * Counted separately for each document of a multi-document stream: anchors do not
     * carry over from one document to the next either, so every document has to
     * define the anchors it replays.
     *
     * @since 2.21.11
     */
    public static final int MAX_REPLAYED_EVENTS = 1_000_000;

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
     * total number of events added by replaying aliases so far, in the current document
     * (see {@link #MAX_REPLAYED_EVENTS})
     *
     * @since 2.21.11
     */
    private int replayedEvents = 0;

    /**
     * Set while fetching the value node of a merge key: that {@link MappingStartEvent}
     * is dropped from the event stream, so it must not be recorded as part of an
     * enclosing anchor either -- otherwise the recorded events are unbalanced and
     * the anchor is never completed
     */
    private boolean recordingSuspended = false;

    public YAMLAnchorReplayingParser(IOContext ctxt, int parserFeatures, int formatFeatures, LoaderOptions loaderOptions, ObjectCodec codec, Reader reader) {
        super(ctxt, parserFeatures, formatFeatures, loaderOptions, codec, reader);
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
        return event;
    }

    @Override
    protected Event getEvent() throws IOException {
        // 2.21.6: merge keys used to be followed by recursing into this method, which
        //   let a document with deeply nested `<<` keys exhaust the stack (with
        //   `StackOverflowError`) before any of the limits here was reached. The merge
        //   continuation is a tail call, so loop instead of recursing.
        while (true) {
            while(!refEvents.isEmpty()) {
                Event event = filterEvent(trackDepth(refEvents.removeFirst()));
                if (event != null) {
                    return event;
                }
            }

            Event event = null;
            while (event == null) {
                event = trackDepth(super.getEvent());
                if (event == null) {
                    return null;
                }
                event = filterEvent(event);
            }

            // 2.21.11: [dataformats-text#829] anchors are scoped to the document that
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

            if (event instanceof AliasEvent) {
                AliasEvent alias = (AliasEvent) event;
                List<Event> events = referencedObjects.get(alias.getAnchor());
                if (events != null) {
                    // only count the expansion: alias itself is replaced by the first
                    // event, so alias to a scalar (single event) is not charged for
                    replayedEvents += events.size() - 1;
                    if (replayedEvents > MAX_REPLAYED_EVENTS) {
                        throw constraintsException("too many events replayed for aliases",
                                replayedEvents, MAX_REPLAYED_EVENTS, "MAX_REPLAYED_EVENTS");
                    }
                    if (refEvents.size() + events.size() > MAX_EVENTS) {
                        throw constraintsException("too many events to replay",
                                refEvents.size() + events.size(), MAX_EVENTS, "MAX_EVENTS");
                    }
                    refEvents.addAll(events);
                    // 2.21.6: [dataformats-text#707] must NOT return the first replayed
                    //   event directly: it has to go through `trackDepth()` like every
                    //   other event, or `globalDepth` drifts down by one per alias
                    //   expansion (and with it, nesting depth validation)
                    continue;
                }
                throw new JsonParseException(this, "invalid alias " + alias.getAnchor());
            }

            if (event instanceof NodeEvent) {
                String anchor = ((NodeEvent) event).getAnchor();
                if (anchor != null) {
                    AnchorContext context = new AnchorContext(anchor);
                    context.events.add(event);
                    if (event instanceof CollectionStartEvent) {
                        tokenStack.push(context);
                    } else {
                        // directly store it
                        finishContext(context);
                    }
                    return event;
                }
            }

            if (event instanceof ScalarEvent) {
                ScalarEvent scalarEvent = (ScalarEvent) event;
                if (scalarEvent.getValue().equals( "<<")) {
                    // expect next node to be a map
                    Event next = nextMergeValue();
                    if (next instanceof MappingStartEvent) {
                        // 2.21.6: [dataformats-text#707] the `MappingStartEvent` of a merged
                        //   map is consumed here and its `MappingEndEvent` filtered out, so
                        //   merge nesting never reaches the usual nesting depth accounting
                        //   and has to be validated explicitly. Use `globalDepth`, which
                        //   counts all collection starts of the underlying event stream:
                        //   structural and merge nesting then share one limit.
                        streamReadConstraints().validateNestingDepth(globalDepth);
                        mergeStack.push(globalDepth);
                        // and then continue with the first event of the merged map
                        continue;
                    }
                    throw new JsonParseException(this,
                            "found field '<<' but value isn't a map");
                }
            }

            if (!recordingSuspended && !tokenStack.isEmpty()) {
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

    /**
     * Fetches the value node of a merge key. This is the one path on which
     * {@link #getEvent()} still calls itself, but it cannot chain: recursing again
     * requires the merge value to be the scalar {@code <<} itself, and that always
     * fails on the following event. The event fetched here is dropped from the
     * stream, so anchor recording is suspended for the duration.
     */
    private Event nextMergeValue() throws IOException {
        final boolean prevSuspended = recordingSuspended;
        recordingSuspended = true;
        try {
            return getEvent();
        } finally {
            recordingSuspended = prevSuspended;
        }
    }
}
