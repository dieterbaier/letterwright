package dieterbaier.letterwright.adapter.out.persistence;

import dieterbaier.letterwright.domain.model.template.LetterTemplate;
import dieterbaier.letterwright.domain.model.template.Letterhead;
import dieterbaier.letterwright.domain.model.template.TemplateId;
import dieterbaier.letterwright.domain.model.template.TemplateVersion;
import java.util.List;

/** Writes templates with plain SQL, as if they had been stored earlier. */
final class StoredTemplates {

    private StoredTemplates() {
    }

    /** Letters and snapshots first: they refer to versions without cascade (ADR-028). */
    static void clear(Database db, TablePrefix prefix) {
        for (String table : List.of("letter", "snapshot", "letter_template_version", "letter_template",
                "letterhead_version", "letterhead")) {
            db.jdbc().sql("DELETE FROM " + prefix.value() + table).update();
        }
    }

    static void insert(Database db, TablePrefix prefix, Letterhead letterhead) {
        db.jdbc().sql("INSERT INTO " + prefix.value() + "letterhead (id, name, type) VALUES (?, ?, ?)")
                .params(text(letterhead.id()), letterhead.name(), letterhead.type().name())
                .update();
        insertVersions(db, prefix.value() + "letterhead_version", "letterhead_id", letterhead.versions());
    }

    static void insert(Database db, TablePrefix prefix, LetterTemplate template) {
        db.jdbc().sql("INSERT INTO " + prefix.value()
                        + "letter_template (id, name, letterhead_id, reference_type) VALUES (?, ?, ?, ?)")
                .params(text(template.id()), template.name(), text(template.letterhead()), template.referenceType())
                .update();
        insertVersions(db, prefix.value() + "letter_template_version", "letter_template_id", template.versions());
    }

    private static void insertVersions(Database db, String table, String owner, List<TemplateVersion> versions) {
        for (TemplateVersion version : versions) {
            db.jdbc().sql("INSERT INTO " + table + " (" + owner + ", number, state, content, sample_data)"
                            + " VALUES (?, ?, ?, ?, ?)")
                    .params(text(version.template()), version.number().value(), version.state().name(),
                            version.content(), DataContextJson.write(version.sampleData()))
                    .update();
        }
    }

    private static String text(TemplateId id) {
        return id.value().toString();
    }
}
