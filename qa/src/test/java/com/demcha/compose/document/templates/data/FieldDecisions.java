package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.invoice.InvoiceServiceLines;
import com.demcha.compose.document.templates.data.invoice.StructuredInvoiceData;
import com.demcha.compose.document.templates.data.proposal.ProposalTitleLines;
import com.demcha.compose.document.templates.data.proposal.StructuredProposalData;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** What a decision about a field is made of: the exemptions there are, and the entries of the lists of decisions. */
final class FieldDecisions {

    /**
     * Why a design may leave a field out, which presets and fields that covers, and under what condition. Each
     * says what it rests on: a decision of the maintainer of the templates, or the data's own Javadoc.
     */
    enum Exemption {
        /**
         * An icon's name picks a mark that repeats what the text beside it says. The maintainer decided that an
         * invoice or a proposal may leave a decorative icon out. The Javadoc of an invoice's line and of a
         * proposal's tile says too that a preset without marks ignores it.
         */
        DECORATIVE_ICON("\\w+(Invoice|Proposal) (.+\\.)?icon", (field, data, printed) -> true),

        /**
         * The icon of a CV's entry, in the CVs that draw no mark an entry names. This rests on the Javadoc of the
         * entry alone, the presets that draw no marks ignore it, and on no decision of the maintainer. A CV that
         * draws them in one section and not in another is not among these, and loses the icon in the other.
         */
        NO_MARKS_AT_THE_ENTRIES("(BlueBanner|BoxedSections|CenteredHeadline|ClassicSerif|CompactMono|EditorialBlue"
                + "|EngineeringResume|Executive|MinimalUnderlined|MintEditorial|ModernProfessional|MonogramSidebar"
                + "|NavySidebar|NordicClean|Panel|ProfessionalSidebar|SidebarPortrait|TealPulse|TimelineMinimal) "
                + "placements\\[]\\.section\\.entries\\[]\\.icon", (field, data, printed) -> true),

        /** The initials stand for the brand's name, which has its own field. By the maintainer's decision. */
        BRAND_INITIALS("\\w+ brand\\.monogram(Top|Bottom)?", (field, data, printed) -> true),

        /** The brand's name, where both its logo and the supplier's legal name are there. By the maintainer's decision. */
        NAME_BESIDE_LOGO("ConsultingInvoice brand\\.name", (field, data, printed) -> {
            StructuredInvoiceData invoice = (StructuredInvoiceData) data;
            return invoice.brand().hasLogo() && !invoice.supplier().legalName().isBlank();
        }),

        /**
         * A caption that is plain from the value it stands over, where that value is printed. By the
         * maintainer's decision.
         */
        EVIDENT_CAPTION("\\w+ (billTo|shipTo)\\.emailLabel|LumaStudioInvoice serviceLines\\.columns\\.index"
                        + "|IndigoProposal investment\\.(itemHeader|amountHeader)|EditorialProposal glance\\.heading",
                (field, data, printed) -> printed.test(captioned(field))),

        /**
         * The part of the due notice a design sets apart, where the notice says the same words. The notice
         * has to be printed in full; that is not asked here, because a notice that is not printed is a loss
         * of its own. The maintainer decided that such an emphasis may be left out.
         */
        EMPHASIS_INSIDE_NOTICE("\\w+ payment\\.dueNoticeEmphasis", (field, data, printed) -> {
            StructuredInvoiceData invoice = (StructuredInvoiceData) data;
            return invoice.payment().dueNotice().contains(invoice.payment().dueNoticeEmphasis());
        }),

        /**
         * The title's first three lines under names of their own, where the lines are printed. The record
         * takes the three from the lines whatever it is given, so they never hold a text of their own and
         * no mark can stand in them. The maintainer decided that the three may be left out.
         */
        LINE_OF_THE_TITLE("\\w+ title\\.(lead|second|third)", (field, data, printed) -> {
            ProposalTitleLines title = ((StructuredProposalData) data).title();
            List<String> named = Stream.of(title.lead(), title.second(), title.third())
                    .filter(line -> !line.isEmpty()).toList();
            return printed.test("title.lines[]")
                    && named.equals(title.lines().subList(0, Math.min(3, title.lines().size())));
        }),

        /**
         * A line's number, where it says no more than the line's place does: every number its place, or unset.
         * By the maintainer's decision.
         */
        NUMBER_BY_PLACE("(Merchant|Metered|Payments|Platform|Workspace)Invoice serviceLines\\.lines\\[]\\.lineNumber",
                (field, data, printed) -> {
                    List<InvoiceServiceLines.Line> lines = ((StructuredInvoiceData) data).serviceLines().lines();
                    for (int i = 0; i < lines.size(); i++) {
                        if (lines.get(i).lineNumber() != 0 && lines.get(i).lineNumber() != i + 1) {
                            return false;
                        }
                    }
                    return true;
                }),

        /**
         * The author's job title in a letter whose design has no line for it under the name, where the
         * name is printed. The maintainer decided it for these six letters and for no CV: a CV has to print
         * the job title. The Javadoc of the author's data says too that the presets with a line for it print
         * it; that alone approves nothing.
         */
        NO_LINE_FOR_THE_JOB_TITLE("(BlueBanner|BoxedSections|ClassicSerif|CompactMono|Executive|ModernProfessional)Letter "
                + "identity\\.jobTitle", (field, data, printed) ->
                printed.test("identity.name.first") && printed.test("identity.name.last"));

        private final String covered;
        private final Condition condition;

        /**
         * @param covered   a pattern of what it covers: the preset's name, a space and the field
         * @param condition when the design may leave the field out
         */
        Exemption(String covered, Condition condition) {
            this.covered = covered;
            this.condition = condition;
        }

        /** Whether the exemption covers this field of this preset. */
        boolean covers(String preset, String field) {
            return (preset + " " + field).matches(covered);
        }

        /** Whether the field may be left out of a document of this data, of which these fields are printed. */
        boolean holds(String field, Object data, Predicate<String> printed) {
            return condition.holds(field, data, printed);
        }
    }

    private interface Condition {
        boolean holds(String field, Object data, Predicate<String> printed);
    }

    /** The value a caption stands over. */
    private static String captioned(String caption) {
        return switch (caption) {
            case "billTo.emailLabel" -> "billTo.email";
            case "shipTo.emailLabel" -> "shipTo.email";
            case "serviceLines.columns.index" -> "serviceLines.lines[].lineNumber";
            case "investment.itemHeader" -> "investment.rows[].label";
            case "investment.amountHeader" -> "investment.rows[].amount";
            case "glance.heading" -> "glance.facts[].value";
            default -> throw new IllegalArgumentException("no value is known that " + caption
                    + " captions: name it in FieldDecisions.captioned");
        };
    }

    /** A field whose own value these presets need not print, by an exemption. */
    record Exempt(Exemption why, String field, List<String> presets) {
    }

    /**
     * A field these presets lose, and why. It records what they do today and approves none of it: what
     * the author gave is missing or wrong on the page. The entry goes when the preset is mended.
     */
    record Loss(String field, String cause, List<String> presets) {
    }

    /**
     * A field these presets would not draw a value of, or a list they would not draw this many rows of,
     * and what their message says about it. It records what they do today and approves none of it: the author
     * gets no document. The entry goes when the preset is mended.
     */
    record Refusal(String field, String message, List<String> presets) {
    }

    /**
     * What is decided about the fields of some families of presets.
     *
     * @param named       the class that holds the lists, which a failure names
     * @param samples     where each preset's sample document comes from
     * @param data        the data the lists are about
     * @param withoutText the fields no mark can stand in, and what is done about each
     * @param exempt      what a design may leave out
     * @param losses      what is lost, each with its cause
     * @param refusals    what is not drawn, each with its message
     */
    record Lists(String named, Map<String, String> samples, Set<Class<?>> data, Map<String, String> withoutText,
                 List<Exempt> exempt, List<Loss> losses, List<Refusal> refusals) {

        /** The exemption a preset leaves the field out by, or null where it has none. */
        Exemption exemptionOf(String preset, String field) {
            return exempt.stream().filter(entry -> entry.field().equals(field) && entry.presets().contains(preset))
                    .map(Exempt::why).findFirst().orElse(null);
        }

        /** Whether the field is on the list of exemptions, or on the list of losses without a case of its own. */
        boolean isNotPrinted(String preset, String field) {
            return exemptionOf(preset, field) != null || losses.stream()
                    .anyMatch(loss -> loss.field().equals(field) && loss.presets().contains(preset));
        }
    }

    private FieldDecisions() {
    }

    static Exempt exempt(Exemption why, String field, List<String> presets) {
        return new Exempt(why, field, presets);
    }

    static Loss loss(String field, String cause, List<String> presets) {
        return new Loss(field, cause, presets);
    }

    static Refusal refusal(String field, String message, List<String> presets) {
        return new Refusal(field, message, presets);
    }
}
