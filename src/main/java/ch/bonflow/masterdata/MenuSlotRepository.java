package ch.bonflow.masterdata;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface MenuSlotRepository extends JpaRepository<MenuSlot, Long> {

    List<MenuSlot> findAllByFolderOrderByPosition(MenuFolder folder);

    Optional<MenuSlot> findByFolderAndPosition(MenuFolder folder, int position);

    @Query("select s from MenuSlot s where s.folder.layout = :layout")
    List<MenuSlot> findAllByLayout(MenuLayout layout);
}
