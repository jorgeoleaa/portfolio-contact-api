package com.jorgeolea.contact.form;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

class ContactValidatorTest {

    private static final String MESSAGE = "A message that is long enough.";

    /** The website has a copy of the same file. A change here must be made there too. */
    @TestFactory
    Stream<DynamicTest> sharedCases() throws Exception {
        try (InputStream file = getClass().getResourceAsStream("/contact-cases.json")) {
            List<Case> cases = JsonMapper.shared().readValue(file, new TypeReference<>() {});
            assertThat(cases).isNotEmpty();
            return cases.stream()
                    .map(
                            item ->
                                    DynamicTest.dynamicTest(
                                            item.name(),
                                            () ->
                                                    assertThat(ContactValidator.validate(item.request()))
                                                            .isEqualTo(item.errors())));
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Ada<ada@example.com>",
                "ada@example.com,eve@example.com",
                "ada@example.com;x",
                "\"ada\"@example.com",
                "ada\u0000@example.com",
                "ada x@example.com",
                "ada@exam:ple.com"
            })
    void rejectsSymbolsWithMeaningInAnAddressHeader(String email) {
        var request = new ContactRequest("Ada", email, "job", MESSAGE, "", "");

        assertThat(ContactValidator.validate(request)).isEqualTo(Map.of("email", "email"));
    }

    @Test
    void missingValuesAreEmptyAndSpacesAroundAreRemoved() {
        var empty = new ContactRequest(null, null, null, null, null, null);
        assertThat(ContactValidator.validate(empty)).hasSize(4).doesNotContainValue("tooShort");

        var spaces = new ContactRequest("  Ada ", " ada@example.com\n", "job", MESSAGE, " ", " t ");
        assertThat(spaces.name()).isEqualTo("Ada");
        assertThat(spaces.website()).isEmpty();
        assertThat(spaces.turnstileToken()).isEqualTo("t");
        assertThat(ContactValidator.validate(spaces)).isEmpty();
    }

    @Test
    void theTextFormDoesNotShowPersonalData() {
        var request = new ContactRequest("Ada", "ada@example.com", "job", MESSAGE, "", "token");

        assertThat(request.toString()).doesNotContain("Ada", "ada@", MESSAGE, "token");
    }

    record Case(
            @com.fasterxml.jackson.annotation.JsonProperty("case") String name,
            Map<String, Object> change,
            Map<String, String> errors) {

        ContactRequest request() {
            Map<String, String> data =
                    new HashMap<>(
                            Map.of(
                                    "name", "Ada",
                                    "email", "ada@example.com",
                                    "reason", "job",
                                    "message", MESSAGE));
            change.forEach((field, value) -> data.put(field, text(value)));
            return new ContactRequest(
                    data.get("name"), data.get("email"), data.get("reason"), data.get("message"), "", "");
        }

        private static String text(Object value) {
            return value instanceof Map<?, ?> map
                    ? "a".repeat((Integer) map.get("repeat"))
                    : (String) value;
        }
    }
}
