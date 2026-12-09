package com.demcha.compose.document.layout;

import com.demcha.compose.document.layout.definitions.*;

import java.util.Objects;

/**
 * Registers the built-in canonical node definitions on a {@link NodeRegistry}.
 *
 * <p>The actual layout logic lives in {@code document.layout.definitions} (one
 * file per node type) and {@link TextFlowSupport} / {@link NodeDefinitionSupport}
 * for shared helpers. This class is the single registration entry point.</p>
 *
 * @author Artem Demchyshyn
 */
public final class BuiltInNodeDefinitions {
    private BuiltInNodeDefinitions() {
    }

    /**
     * Registers every built-in canonical node definition with the supplied registry.
     *
     * @param registry mutable registry to populate
     * @return the same registry after registration
     */
    public static NodeRegistry registerDefaults(NodeRegistry registry) {
        Objects.requireNonNull(registry, "registry");
        return registry
                .register(new ParagraphDefinition())
                .register(new ListDefinition())
                // The pieces a list whose items hold blocks is laid out as.
                .register(new ListItemBlocks.RowsDefinition())
                .register(new ListItemBlocks.BlocksDefinition())
                .register(new ShapeDefinition())
                .register(new SpacerDefinition())
                .register(new LineDefinition())
                .register(new EllipseDefinition())
                .register(new ImageDefinition())
                .register(new BarcodeDefinition())
                .register(new PageBreakDefinition())
                .register(new ContainerDefinition())
                .register(new SectionDefinition())
                .register(new RowDefinition())
                .register(new PageReferenceDefinition())
                .register(new PageFieldDefinition())
                .register(new LayerStackDefinition())
                .register(new ShapeContainerDefinition())
                .register(new TableDefinition())
                .register(new CanvasLayerDefinition())
                .register(new PolygonDefinition())
                .register(new PathDefinition())
                .register(new AlignDefinition())
                .register(new LayoutAnchorDefinition())
                .register(new HorizontalBandsDefinition())
                .register(new HorizontalBandContentDefinition())
                .register(new ChartDefinition());
    }
}
