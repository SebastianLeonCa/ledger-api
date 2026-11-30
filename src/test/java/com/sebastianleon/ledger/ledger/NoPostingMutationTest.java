package com.sebastianleon.ledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Criterio de aceptación del sprint 2 convertido en test: en el código no existe ningún UPDATE ni
 * DELETE sobre postings ni journal_entries (ni en SQL ni en JPQL).
 */
class NoPostingMutationTest {

  private static final Pattern MUTATION =
      Pattern.compile(
          "(?i)\\b(update\\s+(postings|journal_entries|posting|journalentry)\\b"
              + "|delete\\s+from\\s+(postings|journal_entries|posting|journalentry)\\b)");

  @Test
  void sourceCodeNeverUpdatesOrDeletesLedgerRows() throws IOException {
    List<String> offenders;
    try (Stream<Path> files = Files.walk(Path.of("src/main"))) {
      offenders =
          files
              .filter(Files::isRegularFile)
              .filter(p -> p.toString().endsWith(".java") || p.toString().endsWith(".sql"))
              .filter(NoPostingMutationTest::containsMutation)
              .map(Path::toString)
              .toList();
    }
    assertThat(offenders).isEmpty();
  }

  private static boolean containsMutation(Path file) {
    try {
      return MUTATION.matcher(Files.readString(file)).find();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }
}
