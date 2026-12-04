package de.immomaster.admin.internal.text;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence for {@link TextBlock}. */
interface TextBlockRepository extends JpaRepository<TextBlock, Long> {

  Optional<TextBlock> findByKey(String key);

  List<TextBlock> findAllByOrderByKeyAsc();
}
