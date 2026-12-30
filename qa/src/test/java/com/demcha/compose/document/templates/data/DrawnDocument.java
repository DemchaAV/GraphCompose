package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.layout.LayoutGraph;

/**
 * A drawn document: the PDF, and where the layout it was drawn from put everything.
 *
 * @param layout the layout
 * @param pdf    the PDF
 */
record DrawnDocument(LayoutGraph layout, byte[] pdf) {

    /** Draws the session's document. */
    static DrawnDocument of(DocumentSession session) throws Exception {
        return new DrawnDocument(session.layoutGraph(), session.toPdfBytes());
    }
}
