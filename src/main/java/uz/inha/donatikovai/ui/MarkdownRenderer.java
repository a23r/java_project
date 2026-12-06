package uz.inha.donatikovai.ui;

import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import javafx.scene.text.TextFlow;
import javafx.util.Duration;
import org.commonmark.Extension;
import org.commonmark.ext.autolink.AutolinkExtension;
import org.commonmark.ext.gfm.strikethrough.Strikethrough;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TableBody;
import org.commonmark.ext.gfm.tables.TableCell;
import org.commonmark.ext.gfm.tables.TableHead;
import org.commonmark.ext.gfm.tables.TableRow;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.task.list.items.TaskListItemMarker;
import org.commonmark.ext.task.list.items.TaskListItemsExtension;
import org.commonmark.node.BlockQuote;
import org.commonmark.node.BulletList;
import org.commonmark.node.Code;
import org.commonmark.node.CustomNode;
import org.commonmark.node.Emphasis;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Image;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.ListItem;
import org.commonmark.node.OrderedList;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.StrongEmphasis;
import org.commonmark.node.ThematicBreak;
import org.commonmark.parser.Parser;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * CommonMark AST-based native JavaFX Markdown renderer with GFM extensions
 * (tables, strikethrough, task lists, autolinks) and interactive code blocks / links.
 */
public final class MarkdownRenderer {

    private static final List<Extension> EXTENSIONS = List.of(
            TablesExtension.create(),
            StrikethroughExtension.create(),
            TaskListItemsExtension.create(),
            AutolinkExtension.create()
    );

    private static final Parser PARSER = Parser.builder()
            .extensions(EXTENSIONS)
            .build();

    private final Consumer<String> linkHandler;

    public MarkdownRenderer(Consumer<String> linkHandler) {
        this.linkHandler = linkHandler != null ? linkHandler : url -> {};
    }

    /**
     * Parses Markdown source into a CommonMark AST using the shared GFM parser.
     */
    public static org.commonmark.node.Node parse(String markdown) {
        String safeMarkdown = markdown != null ? markdown : "";
        return PARSER.parse(safeMarkdown);
    }

    /**
     * Parses {@code markdown} and replaces {@code target}'s children with rendered JavaFX nodes.
     */
    public void renderInto(VBox target, String markdown) {
        if (target == null) {
            return;
        }
        target.getChildren().setAll(renderBlocks(markdown));
    }

    /**
     * Parses {@code markdown} and returns the rendered top-level JavaFX block nodes.
     */
    public List<javafx.scene.Node> renderBlocks(String markdown) {
        List<javafx.scene.Node> nodes = new ArrayList<>();
        if (markdown == null || markdown.isEmpty()) {
            return nodes;
        }
        org.commonmark.node.Node document = parse(markdown);
        renderBlockChildren(document, nodes, 0);
        return nodes;
    }

    private void renderBlockChildren(org.commonmark.node.Node parent, List<javafx.scene.Node> out, int listDepth) {
        for (org.commonmark.node.Node child = parent.getFirstChild(); child != null; child = child.getNext()) {
            if (child instanceof Heading heading) {
                out.add(renderHeading(heading));
            } else if (child instanceof Paragraph paragraph) {
                TextFlow flow = buildInlineFlow(paragraph, null);
                if (!flow.getChildren().isEmpty()) {
                    out.add(flow);
                }
            } else if (child instanceof FencedCodeBlock fencedCode) {
                out.add(createCodeBlock(
                        extractCodeLanguage(fencedCode.getInfo()),
                        stripTrailingNewline(fencedCode.getLiteral())
                ));
            } else if (child instanceof IndentedCodeBlock indentedCode) {
                out.add(createCodeBlock(
                        "text",
                        stripTrailingNewline(indentedCode.getLiteral())
                ));
            } else if (child instanceof BlockQuote quote) {
                out.add(renderBlockQuote(quote, listDepth));
            } else if (child instanceof BulletList bulletList) {
                out.add(renderBulletList(bulletList, listDepth));
            } else if (child instanceof OrderedList orderedList) {
                out.add(renderOrderedList(orderedList, listDepth));
            } else if (child instanceof ThematicBreak) {
                Region divider = new Region();
                divider.getStyleClass().add("md-divider");
                divider.setMaxWidth(Double.MAX_VALUE);
                out.add(divider);
            } else if (child instanceof TableBlock tableBlock) {
                out.add(renderTable(tableBlock));
            } else if (child instanceof HtmlBlock htmlBlock) {
                String literal = stripTrailingNewline(htmlBlock.getLiteral());
                if (!literal.isBlank()) {
                    TextFlow flow = new TextFlow(createStyledText(literal, InlineStyle.plain(null)));
                    flow.getStyleClass().add("md-paragraph");
                    out.add(flow);
                }
            } else {
                renderBlockChildren(child, out, listDepth);
            }
        }
    }

    private TextFlow renderHeading(Heading heading) {
        int level = Math.max(1, Math.min(6, heading.getLevel()));
        String headingClass = "md-h" + level;
        TextFlow headingFlow = buildInlineFlow(heading, headingClass);
        Insets margin = level <= 2 ? new Insets(8, 0, 2, 0) : new Insets(6, 0, 2, 0);
        VBox.setMargin(headingFlow, margin);
        return headingFlow;
    }

    private VBox renderBlockQuote(BlockQuote quote, int listDepth) {
        List<javafx.scene.Node> children = new ArrayList<>();
        renderBlockChildren(quote, children, listDepth);
        VBox quoteBox = new VBox(6);
        quoteBox.getChildren().setAll(children);
        quoteBox.getStyleClass().add("md-quote");
        quoteBox.setMaxWidth(Double.MAX_VALUE);
        return quoteBox;
    }

    private VBox renderBulletList(BulletList list, int listDepth) {
        VBox listBox = new VBox(5);
        listBox.getStyleClass().add("md-list");
        String bulletSymbol = switch (listDepth) {
            case 0 -> "•";
            case 1 -> "◦";
            default -> "▪";
        };

        for (org.commonmark.node.Node node = list.getFirstChild(); node != null; node = node.getNext()) {
            if (node instanceof ListItem item) {
                listBox.getChildren().add(renderListItem(item, bulletSymbol, listDepth));
            }
        }
        return listBox;
    }

    private VBox renderOrderedList(OrderedList list, int listDepth) {
        VBox listBox = new VBox(5);
        listBox.getStyleClass().add("md-list");
        Integer start = list.getMarkerStartNumber();
        int index = start != null ? start : 1;
        String delimiter = list.getMarkerDelimiter();
        String safeDelimiter = (delimiter != null && !delimiter.isBlank()) ? delimiter : ".";

        for (org.commonmark.node.Node node = list.getFirstChild(); node != null; node = node.getNext()) {
            if (node instanceof ListItem item) {
                listBox.getChildren().add(renderListItem(item, index + safeDelimiter, listDepth));
                index++;
            }
        }
        return listBox;
    }

    private HBox renderListItem(ListItem item, String defaultMarker, int listDepth) {
        TaskListItemMarker taskMarker = findTaskMarker(item);
        javafx.scene.Node markerNode;
        if (taskMarker != null) {
            markerNode = createTaskCheckbox(taskMarker.isChecked());
        } else {
            Label markerLabel = new Label(defaultMarker);
            markerLabel.getStyleClass().add("md-list-marker");
            markerLabel.setMinWidth(Region.USE_PREF_SIZE);
            markerNode = markerLabel;
        }

        List<javafx.scene.Node> bodyNodes = new ArrayList<>();
        renderBlockChildren(item, bodyNodes, listDepth + 1);
        VBox itemBody = new VBox(5);
        itemBody.getStyleClass().add("md-list-content");
        itemBody.getChildren().setAll(bodyNodes);
        HBox.setHgrow(itemBody, Priority.ALWAYS);

        HBox row = new HBox(8, markerNode, itemBody);
        row.setAlignment(Pos.TOP_LEFT);
        row.setPadding(new Insets(0, 0, 0, 4));
        return row;
    }

    private static TaskListItemMarker findTaskMarker(ListItem item) {
        org.commonmark.node.Node first = item.getFirstChild();
        if (first instanceof TaskListItemMarker marker) {
            return marker;
        }
        if (first instanceof Paragraph paragraph && paragraph.getFirstChild() instanceof TaskListItemMarker marker) {
            return marker;
        }
        return null;
    }

    private static StackPane createTaskCheckbox(boolean checked) {
        StackPane box = new StackPane();
        box.setMinSize(15, 15);
        box.setPrefSize(15, 15);
        box.setMaxSize(15, 15);
        box.getStyleClass().add("md-task-box");
        if (checked) {
            box.getStyleClass().add("md-task-box-checked");
            box.getChildren().add(Icons.check(10));
        }
        HBox.setMargin(box, new Insets(3, 0, 0, 0));
        return box;
    }

    private VBox renderTable(TableBlock tableBlock) {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("md-table-grid");
        grid.setMaxWidth(Double.MAX_VALUE);

        int rowIndex = 0;
        int bodyRowIndex = 0;
        int maxCols = 0;

        for (org.commonmark.node.Node section = tableBlock.getFirstChild(); section != null; section = section.getNext()) {
            boolean isHeaderSection = section instanceof TableHead;
            if (!isHeaderSection && !(section instanceof TableBody)) {
                continue;
            }
            for (org.commonmark.node.Node rowNode = section.getFirstChild(); rowNode != null; rowNode = rowNode.getNext()) {
                if (!(rowNode instanceof TableRow tableRow)) {
                    continue;
                }
                int colIndex = 0;
                for (org.commonmark.node.Node cellNode = tableRow.getFirstChild(); cellNode != null; cellNode = cellNode.getNext()) {
                    if (!(cellNode instanceof TableCell cell)) {
                        continue;
                    }
                    StackPane cellPane = createTableCell(cell, isHeaderSection || cell.isHeader(), bodyRowIndex);
                    grid.add(cellPane, colIndex, rowIndex);
                    colIndex++;
                }
                maxCols = Math.max(maxCols, colIndex);
                if (!isHeaderSection) {
                    bodyRowIndex++;
                }
                rowIndex++;
            }
        }

        for (int c = 0; c < maxCols; c++) {
            ColumnConstraints col = new ColumnConstraints();
            col.setHgrow(Priority.SOMETIMES);
            col.setFillWidth(true);
            grid.getColumnConstraints().add(col);
        }

        VBox container = new VBox(grid);
        container.getStyleClass().add("md-table");
        container.setMaxWidth(Double.MAX_VALUE);

        Rectangle clip = new Rectangle();
        clip.setArcWidth(24);
        clip.setArcHeight(24);
        clip.widthProperty().bind(container.widthProperty());
        clip.heightProperty().bind(container.heightProperty());
        container.setClip(clip);

        return container;
    }

    private StackPane createTableCell(TableCell cell, boolean isHeader, int bodyRowIndex) {
        TableCell.Alignment alignment = cell.getAlignment();
        Pos boxPos = toStackAlignment(alignment);
        TextAlignment textAlign = toTextAlignment(alignment);

        String baseClass = isHeader ? "md-table-header-text" : "md-table-cell-text";
        TextFlow flow = buildInlineFlow(cell, baseClass);
        flow.setTextAlignment(textAlign);

        StackPane cellPane = new StackPane(flow);
        cellPane.setAlignment(boxPos);
        cellPane.setMaxWidth(Double.MAX_VALUE);
        cellPane.setMaxHeight(Double.MAX_VALUE);
        GridPane.setHgrow(cellPane, Priority.ALWAYS);
        GridPane.setFillWidth(cellPane, true);
        GridPane.setFillHeight(cellPane, true);

        if (isHeader) {
            cellPane.getStyleClass().add("md-table-header-cell");
        } else {
            cellPane.getStyleClass().add("md-table-cell");
            if (bodyRowIndex == 0) {
                cellPane.getStyleClass().add("md-table-cell-first-row");
            }
            if (bodyRowIndex % 2 == 1) {
                cellPane.getStyleClass().add("md-table-row-alt");
            }
        }
        return cellPane;
    }

    private static Pos toStackAlignment(TableCell.Alignment alignment) {
        if (alignment == null) {
            return Pos.CENTER_LEFT;
        }
        return switch (alignment) {
            case CENTER -> Pos.CENTER;
            case RIGHT -> Pos.CENTER_RIGHT;
            case LEFT -> Pos.CENTER_LEFT;
        };
    }

    private static TextAlignment toTextAlignment(TableCell.Alignment alignment) {
        if (alignment == null) {
            return TextAlignment.LEFT;
        }
        return switch (alignment) {
            case CENTER -> TextAlignment.CENTER;
            case RIGHT -> TextAlignment.RIGHT;
            case LEFT -> TextAlignment.LEFT;
        };
    }

    private VBox createCodeBlock(String displayLang, String safeCode) {
        Label langLabel = new Label(displayLang);
        langLabel.getStyleClass().add("code-lang");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button copyButton = new Button("Copy");
        copyButton.setGraphic(Icons.copy(13));
        copyButton.getStyleClass().add("code-copy-button");
        copyButton.setOnAction(event -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(safeCode);
            Clipboard.getSystemClipboard().setContent(content);

            copyButton.setText("Copied");
            copyButton.setGraphic(Icons.check(13));
            if (!copyButton.getStyleClass().contains("copied")) {
                copyButton.getStyleClass().add("copied");
            }
            PauseTransition reset = new PauseTransition(Duration.seconds(1.5));
            reset.setOnFinished(e -> {
                copyButton.setText("Copy");
                copyButton.setGraphic(Icons.copy(13));
                copyButton.getStyleClass().remove("copied");
            });
            reset.play();
        });

        HBox header = new HBox(8, langLabel, spacer, copyButton);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("md-code-header");

        Label codeLabel = new Label(safeCode);
        codeLabel.setWrapText(true);
        codeLabel.setMaxWidth(Double.MAX_VALUE);
        codeLabel.getStyleClass().add("code-text");

        VBox codeBox = new VBox(header, codeLabel);
        codeBox.getStyleClass().add("md-code-block");
        codeBox.setMaxWidth(Double.MAX_VALUE);
        return codeBox;
    }

    private TextFlow buildInlineFlow(org.commonmark.node.Node parent, String baseStyleClass) {
        TextFlow flow = new TextFlow();
        flow.getStyleClass().add("md-paragraph");
        appendInlineNodes(parent, flow, InlineStyle.plain(baseStyleClass));
        return flow;
    }

    private void appendInlineNodes(org.commonmark.node.Node parent, TextFlow flow, InlineStyle style) {
        for (org.commonmark.node.Node child = parent.getFirstChild(); child != null; child = child.getNext()) {
            if (child instanceof org.commonmark.node.Text textNode) {
                flow.getChildren().add(createStyledText(textNode.getLiteral(), style));
            } else if (child instanceof Code codeNode) {
                flow.getChildren().add(createInlineCodeText(codeNode.getLiteral(), style));
            } else if (child instanceof StrongEmphasis) {
                appendInlineNodes(child, flow, style.withBold(true));
            } else if (child instanceof Emphasis) {
                appendInlineNodes(child, flow, style.withItalic(true));
            } else if (child instanceof Strikethrough) {
                appendInlineNodes(child, flow, style.withStrikethrough(true));
            } else if (child instanceof Link link) {
                String safeUrl = sanitizeUrl(link.getDestination());
                InlineStyle linkStyle = style.withLinkUrl(safeUrl);
                int beforeCount = flow.getChildren().size();
                appendInlineNodes(link, flow, linkStyle);
                if (flow.getChildren().size() == beforeCount && link.getDestination() != null && !link.getDestination().isEmpty()) {
                    flow.getChildren().add(createStyledText(link.getDestination(), linkStyle));
                }
            } else if (child instanceof Image image) {
                int beforeCount = flow.getChildren().size();
                appendInlineNodes(image, flow, style);
                if (flow.getChildren().size() == beforeCount) {
                    String fallback = (image.getTitle() != null && !image.getTitle().isBlank())
                            ? image.getTitle()
                            : "[image]";
                    flow.getChildren().add(createStyledText(fallback, style));
                }
            } else if (child instanceof SoftLineBreak || child instanceof HardLineBreak) {
                flow.getChildren().add(createStyledText("\n", style));
            } else if (child instanceof HtmlInline htmlInline) {
                String literal = htmlInline.getLiteral() != null ? htmlInline.getLiteral() : "";
                if (literal.trim().matches("(?i)<br\\s*/?>")) {
                    flow.getChildren().add(createStyledText("\n", style));
                } else {
                    flow.getChildren().add(createStyledText(literal, style));
                }
            } else if (child instanceof TaskListItemMarker) {
                // Rendered as the leading checkbox in renderListItem.
            } else if (child instanceof CustomNode) {
                appendInlineNodes(child, flow, style);
            } else {
                appendInlineNodes(child, flow, style);
            }
        }
    }

    private Text createStyledText(String content, InlineStyle style) {
        Text t = new Text(content != null ? content : "");
        t.getStyleClass().add("md-text");
        applySharedStyle(t, style);
        return t;
    }

    private Text createInlineCodeText(String content, InlineStyle style) {
        Text t = new Text(content != null ? content : "");
        t.getStyleClass().add("md-text");
        t.getStyleClass().add("md-inline-code");
        applySharedStyle(t, style);
        return t;
    }

    private void applySharedStyle(Text textNode, InlineStyle style) {
        if (style.baseStyleClass() != null && !style.baseStyleClass().isBlank()) {
            textNode.getStyleClass().add(style.baseStyleClass());
        }
        if (style.bold()) {
            textNode.getStyleClass().add("md-text-bold");
        }
        if (style.italic()) {
            textNode.getStyleClass().add("md-text-italic");
        }
        if (style.strikethrough()) {
            textNode.getStyleClass().add("md-text-strike");
            textNode.setStrikethrough(true);
        }
        if (style.linkUrl() != null) {
            String targetUrl = style.linkUrl();
            textNode.getStyleClass().add("md-link");
            textNode.setCursor(Cursor.HAND);
            Tooltip.install(textNode, new Tooltip(targetUrl));
            textNode.setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY) {
                    linkHandler.accept(targetUrl);
                    event.consume();
                }
            });
        }
    }

    /**
     * Validates and normalizes link destinations to safe external protocols ({@code http}, {@code https}, {@code mailto}).
     * Returns {@code null} for unsupported or malformed URIs (e.g. {@code javascript:}, {@code file:}).
     */
    static String sanitizeUrl(String rawUrl) {
        if (rawUrl == null) {
            return null;
        }
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        String candidate = trimmed.toLowerCase(Locale.ROOT).startsWith("www.")
                ? "https://" + trimmed
                : trimmed;

        try {
            URI uri = new URI(candidate);
            String scheme = uri.getScheme();
            if (scheme == null) {
                return null;
            }
            String lowerScheme = scheme.toLowerCase(Locale.ROOT);
            if ("http".equals(lowerScheme) || "https".equals(lowerScheme)) {
                return (uri.getHost() != null && !uri.getHost().isBlank()) ? uri.toString() : null;
            }
            if ("mailto".equals(lowerScheme)) {
                String ssp = uri.getSchemeSpecificPart();
                return (ssp != null && !ssp.isBlank()) ? uri.toString() : null;
            }
            return null;
        } catch (URISyntaxException ex) {
            return null;
        }
    }

    static String extractCodeLanguage(String info) {
        if (info == null || info.isBlank()) {
            return "text";
        }
        String[] parts = info.trim().split("\\s+", 2);
        return parts[0].isEmpty() ? "text" : parts[0].toLowerCase(Locale.ROOT);
    }

    static String stripTrailingNewline(String literal) {
        if (literal == null || literal.isEmpty()) {
            return "";
        }
        if (literal.endsWith("\r\n")) {
            return literal.substring(0, literal.length() - 2);
        }
        if (literal.endsWith("\n")) {
            return literal.substring(0, literal.length() - 1);
        }
        return literal;
    }

    private record InlineStyle(
            String baseStyleClass,
            boolean bold,
            boolean italic,
            boolean strikethrough,
            String linkUrl
    ) {
        static InlineStyle plain(String baseStyleClass) {
            return new InlineStyle(baseStyleClass, false, false, false, null);
        }

        InlineStyle withBold(boolean value) {
            return new InlineStyle(baseStyleClass, value, italic, strikethrough, linkUrl);
        }

        InlineStyle withItalic(boolean value) {
            return new InlineStyle(baseStyleClass, bold, value, strikethrough, linkUrl);
        }

        InlineStyle withStrikethrough(boolean value) {
            return new InlineStyle(baseStyleClass, bold, italic, value, linkUrl);
        }

        InlineStyle withLinkUrl(String url) {
            return new InlineStyle(baseStyleClass, bold, italic, strikethrough, url);
        }
    }
}
