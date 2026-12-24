package com.demcha.compose.document.backend.fixed;

import com.demcha.compose.document.api.Internal;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.output.DocumentOutputOptions;
import org.slf4j.LoggerFactory;

/**
 * Backend that consumes a resolved v2 layout graph.
 *
 * @param <R> render result type
 */
public interface FixedLayoutBackend<R> {

    /**
     * Returns the backend identifier used for diagnostics and manifests.
     *
     * @return stable backend name
     */
    String name();

    /**
     * Renders one resolved layout graph.
     *
     * @param graph   resolved graph emitted by the semantic compiler
     * @param context render-pass configuration and output target
     * @return backend-specific render result
     * @throws Exception if rendering fails
     */
    R render(LayoutGraph graph, FixedLayoutRenderContext context) throws Exception;

    /**
     * Renders one resolved layout graph for a session that has output options set, which
     * {@link #render(LayoutGraph, FixedLayoutRenderContext)} is not given.
     *
     * <p>Not part of the public API: {@code DocumentSession.render(backend)} calls it, and the
     * PDF backend overrides it to apply the session's protection. This default renders as if
     * there were no options, and logs a warning on every call when a protection is among them:
     * the output could otherwise open for anyone with nothing said about it. For the metadata,
     * the watermark, the headers and footers, and the viewer preferences it logs one warning
     * each, once in a process for each backend class. A backend that wraps another one gets
     * this default, whatever the wrapped backend can do.</p>
     *
     * @param graph          resolved graph emitted by the semantic compiler
     * @param context        render-pass configuration and output target
     * @param sessionOptions output options set on the session
     * @return backend-specific render result
     * @throws Exception if rendering fails
     * @since 2.6.2
     */
    @Internal
    default R render(LayoutGraph graph,
                     FixedLayoutRenderContext context,
                     DocumentOutputOptions sessionOptions) throws Exception {
        if (sessionOptions.protection() != null) {
            LoggerFactory.getLogger(FixedLayoutBackend.class).warn(
                    "Backend '{}' does not read the protection set on the session: its passwords and "
                    + "permissions are not applied. For a protected PDF, pass the PDF backend itself "
                    + "to session.render(...). If this backend wraps the PDF one, set the protection "
                    + "on that one instead of on the session.",
                    name());
        }
        UnreadSessionOptions.warn(this, sessionOptions);
        return render(graph, context);
    }
}



