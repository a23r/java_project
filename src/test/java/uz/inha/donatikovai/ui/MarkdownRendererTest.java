package uz.inha.donatikovai.ui;

import org.commonmark.ext.gfm.strikethrough.Strikethrough;
import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TableBody;
import org.commonmark.ext.gfm.tables.TableCell;
import org.commonmark.ext.gfm.tables.TableHead;
import org.commonmark.ext.gfm.tables.TableRow;
import org.commonmark.ext.task.list.items.TaskListItemMarker;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.BulletList;
import org.commonmark.node.CustomNode;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.Node;
import org.commonmark.node.StrongEmphasis;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Headless unit tests for {@link MarkdownRenderer}'s CommonMark AST parsing and sanitization helpers.
 * Intentionally avoids instantiating JavaFX {@code Control} classes so tests run without FX toolkit init.
 */
class MarkdownRendererTest {

    @Test
    void parsesGfmTableWithAlignmentsAndInlineFormatting() {
        String md = """
                | День | Погода | Осадки |
                |:---|:---:|---:|
                | Пн 7.12 | **+8** / 0 | 0–29% |
                | Вт 8.12 | `+10` | [prognoz](https://pogoda.uz) |
                """;

        Node document = MarkdownRenderer.parse(md);
        List<TableBlock> tables = collectNodes(document, TableBlock.class);
        assertEquals(1, tables.size());

        TableBlock table = tables.get(0);
        List<TableHead> heads = collectNodes(table, TableHead.class);
        List<TableBody> bodies = collectNodes(table, TableBody.class);
        assertEquals(1, heads.size());
        assertEquals(1, bodies.size());

        List<TableRow> headerRows = collectNodes(heads.get(0), TableRow.class);
        assertEquals(1, headerRows.size());
        List<TableCell> headerCells = collectNodes(headerRows.get(0), TableCell.class);
        assertEquals(3, headerCells.size());
        assertEquals(TableCell.Alignment.LEFT, headerCells.get(0).getAlignment());
        assertEquals(TableCell.Alignment.CENTER, headerCells.get(1).getAlignment());
        assertEquals(TableCell.Alignment.RIGHT, headerCells.get(2).getAlignment());

        List<TableRow> bodyRows = collectNodes(bodies.get(0), TableRow.class);
        assertEquals(2, bodyRows.size());
        assertFalse(collectNodes(bodyRows.get(0), StrongEmphasis.class).isEmpty());
        assertEquals(1, collectNodes(bodyRows.get(1), Link.class).size());
    }

    @Test
    void parsesStrikethroughTaskListsAndAutolinks() {
        String md = """
                - [x] Done ~~old item~~
                - [ ] Visit https://example.com and www.example.org
                """;

        Node document = MarkdownRenderer.parse(md);
        List<TaskListItemMarker> taskMarkers = collectNodes(document, TaskListItemMarker.class);
        assertEquals(2, taskMarkers.size());
        assertTrue(taskMarkers.get(0).isChecked());
        assertFalse(taskMarkers.get(1).isChecked());

        List<Strikethrough> strikes = collectNodes(document, Strikethrough.class);
        assertEquals(1, strikes.size());

        List<Link> links = collectNodes(document, Link.class);
        assertEquals(2, links.size());
        assertEquals("https://example.com", links.get(0).getDestination());
        assertTrue(links.get(1).getDestination().contains("example.org"));
    }

    @Test
    void parsesNestedListsAndNestedBoldLink() {
        String md = """
                - Outer **[Bold Link](https://openrouter.ai)**
                  - Inner item
                """;

        Node document = MarkdownRenderer.parse(md);
        List<BulletList> lists = collectNodes(document, BulletList.class);
        assertEquals(2, lists.size());

        List<StrongEmphasis> bolds = collectNodes(document, StrongEmphasis.class);
        assertEquals(1, bolds.size());
        List<Link> nestedLinks = collectNodes(bolds.get(0), Link.class);
        assertEquals(1, nestedLinks.size());
        assertEquals("https://openrouter.ai", nestedLinks.get(0).getDestination());
    }

    @Test
    void parsesFencedCodeBlockAndHelperUtilities() {
        String md = """
                ```java {highlight=1}
                System.out.println("hi");
                ```
                """;

        Node document = MarkdownRenderer.parse(md);
        List<FencedCodeBlock> blocks = collectNodes(document, FencedCodeBlock.class);
        assertEquals(1, blocks.size());

        FencedCodeBlock block = blocks.get(0);
        assertEquals("java", MarkdownRenderer.extractCodeLanguage(block.getInfo()));
        assertEquals("System.out.println(\"hi\");", MarkdownRenderer.stripTrailingNewline(block.getLiteral()));
        assertEquals("text", MarkdownRenderer.extractCodeLanguage("   "));
        assertEquals("text", MarkdownRenderer.extractCodeLanguage(null));
        assertEquals("line1\nline2", MarkdownRenderer.stripTrailingNewline("line1\nline2\r\n"));
    }

    @Test
    void sanitizesSafeAndUnsafeUrls() {
        assertEquals("https://example.com/path?a=1", MarkdownRenderer.sanitizeUrl("  https://example.com/path?a=1 "));
        assertEquals("http://localhost:8080", MarkdownRenderer.sanitizeUrl("http://localhost:8080"));
        assertEquals("https://www.example.com", MarkdownRenderer.sanitizeUrl("www.example.com"));
        assertEquals("mailto:dev@example.com", MarkdownRenderer.sanitizeUrl("mailto:dev@example.com"));

        assertNull(MarkdownRenderer.sanitizeUrl(null));
        assertNull(MarkdownRenderer.sanitizeUrl("   "));
        assertNull(MarkdownRenderer.sanitizeUrl("javascript:alert(1)"));
        assertNull(MarkdownRenderer.sanitizeUrl("file:///etc/passwd"));
        assertNull(MarkdownRenderer.sanitizeUrl("ht tp://[broken"));
        assertNull(MarkdownRenderer.sanitizeUrl("relative/path"));
        assertNotNull(assertInstanceOf(Node.class, MarkdownRenderer.parse(null)));
    }

    private static <T extends Node> List<T> collectNodes(Node root, Class<T> type) {
        List<T> matches = new ArrayList<>();
        root.accept(new AbstractVisitor() {
            @Override
            public void visit(CustomNode customNode) {
                if (type.isInstance(customNode)) {
                    matches.add(type.cast(customNode));
                }
                super.visit(customNode);
            }

            @Override
            protected void visitChildren(Node parent) {
                for (Node child = parent.getFirstChild(); child != null; child = child.getNext()) {
                    if (type.isInstance(child) && !(child instanceof CustomNode)) {
                        matches.add(type.cast(child));
                    }
                    child.accept(this);
                }
            }
        });
        return matches;
    }
}
