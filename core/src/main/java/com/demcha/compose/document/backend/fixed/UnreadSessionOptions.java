package com.demcha.compose.document.backend.fixed;

import com.demcha.compose.document.output.DocumentOutputOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Says in the log which settings of a session a backend is not given, once in a process for each
 * backend class and setting, so that a server does not fill its log.
 *
 * <p>The protection is not among them: {@link FixedLayoutBackend} warns about it on every render.
 * Neither are the page zones, which are part of the layout and reach every backend with it.</p>
 */
final class UnreadSessionOptions {

    /** What the log has said in this process. */
    static final Set<Warned> WARNED = ConcurrentHashMap.newKeySet();

    private static final Logger LOG = LoggerFactory.getLogger(FixedLayoutBackend.class);

    private UnreadSessionOptions() {
    }

    static void warn(FixedLayoutBackend<?> backend, DocumentOutputOptions sessionOptions) {
        warnIf(sessionOptions.metadata() != null, backend, "metadata");
        warnIf(sessionOptions.watermark() != null, backend, "watermark");
        warnIf(!sessionOptions.headersAndFooters().isEmpty(), backend, "headers and footers");
        warnIf(sessionOptions.viewerPreferences() != null, backend, "viewer preferences");
    }

    private static void warnIf(boolean set, FixedLayoutBackend<?> backend, String setting) {
        if (set && WARNED.add(new Warned(backend.getClass().getName(), setting))) {
            LOG.warn("Backend '{}' is not given the {} set on the session and writes only its own. If it, "
                     + "or a backend it wraps, has such a setting, set it there. This is logged once in "
                     + "a process for each backend class and setting.",
                    backend.name(), setting);
        }
    }

    /**
     * One warning given. The class goes by its name, since the class itself would keep its loader
     * alive, and {@link FixedLayoutBackend#name()} may differ from one instance to the next.
     */
    record Warned(String backendClass, String setting) {
    }
}
