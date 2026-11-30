package ch.bonflow.masterdata;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentMethodRepository extends JpaRepository<PaymentMethod, Long> {

    List<PaymentMethod> findAllByOrderBySortOrderAscNameAsc();

    List<PaymentMethod> findAllByActiveTrueOrderBySortOrderAscNameAsc();
}
