package ch.ahdis.gazelle.itbbridge.gitb;

import com.gitb.model.core.AnyContent;
import com.gitb.model.core.ValueEmbeddingEnumeration;
import com.gitb.model.tr.ReportItem;
import com.gitb.model.tr.SeverityLevel;
import com.gitb.model.tr.TAR;
import com.gitb.model.tr.TestResultType;
import com.gitb.model.tr.ValidationCounters;

import java.time.ZonedDateTime;
import java.util.List;

/** Builds GITB TARs: a map of context items, report items, and counters that count the items by level. */
public final class Tars {

    private Tars() {
    }

    /** A string context item; a null value is written as the empty string. */
    public static AnyContent content(String name, String value) {
        return content(name, value, null);
    }

    public static AnyContent content(String name, String value, String mimeType) {
        AnyContent content = new AnyContent();
        content.setName(name);
        content.setValue(value == null ? "" : value);
        content.setEmbeddingMethod(ValueEmbeddingEnumeration.STRING);
        content.setType("string");
        content.setMimeType(mimeType);
        return content;
    }

    public static ReportItem item(SeverityLevel level, String description) {
        ReportItem item = new ReportItem();
        item.setLevel(level);
        item.setDescription(description);
        return item;
    }

    public static ReportItem info(String description) {
        return item(SeverityLevel.INFO, description);
    }

    public static ReportItem warning(String description) {
        return item(SeverityLevel.WARNING, description);
    }

    public static ReportItem error(String description) {
        return item(SeverityLevel.ERROR, description);
    }

    public static TAR tar(TestResultType result, List<AnyContent> context, List<ReportItem> items) {
        TAR tar = new TAR();
        tar.setDate(ZonedDateTime.now());
        tar.setResult(result);
        AnyContent map = new AnyContent();
        map.setType("map");
        map.getItem().addAll(context);
        tar.setContext(map);
        tar.getItems().addAll(items);
        ValidationCounters counters = new ValidationCounters();
        counters.setNrOfAssertions(count(items, SeverityLevel.INFO));
        counters.setNrOfWarnings(count(items, SeverityLevel.WARNING));
        counters.setNrOfErrors(count(items, SeverityLevel.ERROR));
        tar.setCounters(counters);
        return tar;
    }

    private static int count(List<ReportItem> items, SeverityLevel level) {
        return (int) items.stream().filter(item -> item.getLevel() == level).count();
    }
}
