package ticketagent.application;

import java.util.StringJoiner;

/** A message for the model divided by headings, so that the customer's text is not confused with facts. */
final class Sections {
    private Sections() {}

    /** @param titlesAndTexts alternating heading and text */
    static String of(String... titlesAndTexts) {
        StringJoiner body = new StringJoiner("\n\n");
        for (int i = 0; i < titlesAndTexts.length; i += 2) {
            body.add("## " + titlesAndTexts[i] + "\n" + titlesAndTexts[i + 1]);
        }
        return body.toString();
    }
}
