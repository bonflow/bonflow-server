package ch.bonflow.masterdata;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MenuFolderRepository extends JpaRepository<MenuFolder, Long> {

    Optional<MenuFolder> findByLayoutAndParentIsNull(MenuLayout layout);

    List<MenuFolder> findAllByLayout(MenuLayout layout);
}
