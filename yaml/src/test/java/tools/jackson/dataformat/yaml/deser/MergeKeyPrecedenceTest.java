package tools.jackson.dataformat.yaml.deser;

import org.junit.jupiter.api.Test;

import tools.jackson.dataformat.yaml.ModuleTestBase;
import tools.jackson.dataformat.yaml.YAMLAnchorReplayingFactory;
import tools.jackson.dataformat.yaml.YAMLMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests for precedence of YAML merge keys ({@code <<}) read through
 * {@link YAMLAnchorReplayingFactory}: an entry of the merged Object is used only for a
 * property the merging Object does not define itself, wherever the {@code <<} key sits
 * in it (as per <a href="https://yaml.org/type/merge.html">the merge key spec</a>:
 * "each of its key/value pairs is inserted into the current mapping, unless the key
 * already exists in it").
 */
public class MergeKeyPrecedenceTest
    extends ModuleTestBase
{
    private final YAMLMapper MAPPER = mapperBuilder(new YAMLAnchorReplayingFactory()).build();

    /**
     * Merge key last: the merged values used to replace the properties defined above it.
     */
    @Test
    public void testMergeKeyAfterOwnProperty() throws Exception
    {
        final String YAML = """
            base: &b
              role: admin
              region: eu
            obj:
              role: user
              <<: *b
            """;
        assertEquals("{\"role\":\"user\",\"region\":\"eu\"}",
                MAPPER.readTree(YAML).get("obj").toString());
    }

    /**
     * Merge key first: the common form, and the one that already worked.
     */
    @Test
    public void testMergeKeyBeforeOwnProperty() throws Exception
    {
        final String YAML = """
            base: &b
              role: admin
              region: eu
            obj:
              <<: *b
              role: user
            """;
        assertEquals("{\"role\":\"user\",\"region\":\"eu\"}",
                MAPPER.readTree(YAML).get("obj").toString());
    }

    /**
     * Merge key in the middle: properties on either side of it win.
     */
    @Test
    public void testMergeKeyBetweenOwnProperties() throws Exception
    {
        final String YAML = """
            base: &b
              a: base-a
              b: base-b
              c: base-c
            obj:
              a: own-a
              <<: *b
              c: own-c
            """;
        assertEquals("{\"a\":\"own-a\",\"b\":\"base-b\",\"c\":\"own-c\"}",
                MAPPER.readTree(YAML).get("obj").toString());
    }

    /**
     * Skipping an entry of the merged Object has to skip all of its value, not just a
     * scalar.
     */
    @Test
    public void testOwnStructuredValueNotReplaced() throws Exception
    {
        final String YAML = """
            base: &b
              conf:
                a: 1
                b: 2
              list:
                - 1
                - 2
              role: admin
            obj:
              conf:
                own: true
              list: [9]
              <<: *b
            """;
        assertEquals("{\"conf\":{\"own\":true},\"list\":[9],\"role\":\"admin\"}",
                MAPPER.readTree(YAML).get("obj").toString());
    }

    /**
     * Nested merge keys: each level keeps what it defines itself.
     */
    @Test
    public void testNestedMergeKeys() throws Exception
    {
        final String YAML = """
            inner: &i
              x: inner-x
              y: inner-y
            mid: &m
              x: mid-x
              <<: *i
            obj:
              x: obj-x
              <<: *m
            """;
        assertEquals("{\"x\":\"mid-x\",\"y\":\"inner-y\"}",
                MAPPER.readTree(YAML).get("mid").toString());
        assertEquals("{\"x\":\"obj-x\",\"y\":\"inner-y\"}",
                MAPPER.readTree(YAML).get("obj").toString());
    }

    /**
     * Chained merges: an Object that overrides an entry of its own merge is replayed with
     * the overridden name twice, and the Object merging it has to keep the second,
     * overriding value rather than treat it as a name already taken.
     */
    @Test
    public void testChainedMergeKeysWithOverride() throws Exception
    {
        final String YAML = """
            default: &default
              host: localhost
              pool: 5
            production: &production
              <<: *default
              host: db.example.com
            reporting:
              <<: *production
              pool: 1
            nightly:
              pool: 2
              <<: *production
            """;
        assertEquals("{\"host\":\"db.example.com\",\"pool\":5}",
                MAPPER.readTree(YAML).get("production").toString());
        assertEquals("{\"host\":\"db.example.com\",\"pool\":1}",
                MAPPER.readTree(YAML).get("reporting").toString());
        assertEquals("{\"pool\":2,\"host\":\"db.example.com\"}",
                MAPPER.readTree(YAML).get("nightly").toString());
    }

    /**
     * A merge inside an anchored Object: the anchor must replay what the Object actually
     * contains, so an alias of it gets the same precedence.
     */
    @Test
    public void testMergeKeyWithinReusedAnchor() throws Exception
    {
        final String YAML = """
            toMerge: &mg
              v1: merged
              v2: b
            obj1: &o
              v1: own
              <<: *mg
            obj2: *o
            """;
        final String EXP = "{\"v1\":\"own\",\"v2\":\"b\"}";
        assertEquals(EXP, MAPPER.readTree(YAML).get("obj1").toString());
        assertEquals(EXP, MAPPER.readTree(YAML).get("obj2").toString());
    }

    /**
     * Of two merge keys, the first one wins: the spec gives earlier mappings precedence.
     */
    @Test
    public void testFirstMergeKeyWins() throws Exception
    {
        final String YAML = """
            b1: &b1
              p: b1-p
              q: b1-q
            b2: &b2
              p: b2-p
              r: b2-r
            obj:
              <<: *b1
              <<: *b2
            """;
        assertEquals("{\"p\":\"b1-p\",\"q\":\"b1-q\",\"r\":\"b2-r\"}",
                MAPPER.readTree(YAML).get("obj").toString());
    }

    /**
     * Precedence is per Object, so the Array element that defines the property keeps it
     * and the one that does not inherits it.
     */
    @Test
    public void testMergeKeyInArrayElements() throws Exception
    {
        final String YAML = """
            base: &b
              k: base
            list:
              - k: own
                <<: *b
              - <<: *b
            """;
        assertEquals("[{\"k\":\"own\"},{\"k\":\"base\"}]",
                MAPPER.readTree(YAML).get("list").toString());
    }

    /**
     * Duplicate property names that do not come from a merge keep being read as before,
     * last one winning.
     */
    @Test
    public void testDuplicatePropertiesWithoutMergeKey() throws Exception
    {
        final String YAML = """
            obj:
              k: first
              k: second
            """;
        assertEquals("{\"k\":\"second\"}",
                MAPPER.readTree(YAML).get("obj").toString());
    }
}
