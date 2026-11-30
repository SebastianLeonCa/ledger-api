package com.sebastianleon.ledger.ledger;

import java.util.UUID;
import org.springframework.data.repository.Repository;

/**
 * Extiende {@code Repository} y no {@code JpaRepository} a propósito: solo expone {@code save}, así
 * no existe ningún método para borrar o modificar asientos.
 */
interface JournalEntryRepository extends Repository<JournalEntry, UUID> {

  JournalEntry save(JournalEntry entry);
}
