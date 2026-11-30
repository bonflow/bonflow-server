package ch.bonflow.masterdata;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MenuLayoutRepository extends JpaRepository<MenuLayout, Long> {

    Optional<MenuLayout> findByDeviceType(DeviceType deviceType);
}
