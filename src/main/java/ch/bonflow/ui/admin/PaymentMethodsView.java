package ch.bonflow.ui.admin;

import ch.bonflow.masterdata.MasterDataTransferService;
import ch.bonflow.masterdata.PaymentMethod;
import ch.bonflow.masterdata.PaymentMethodRepository;
import ch.bonflow.masterdata.TransferSection;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.textfield.IntegerField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import jakarta.annotation.security.RolesAllowed;

@Route(value = "admin/payment-methods", layout = AdminLayout.class)
@PageTitle("Zahlmittel | BonFlow Admin")
@RolesAllowed({"ADMIN", "MANAGER"})
public class PaymentMethodsView extends CrudView<PaymentMethod> {

    private final PaymentMethodRepository repository;

    public PaymentMethodsView(PaymentMethodRepository repository, MasterDataTransferService transfer) {
        super("Zahlmittel", repository, PaymentMethod::new);
        this.repository = repository;
        enableTransfer(transfer, TransferSection.PAYMENT_METHODS);
        init();
    }

    @Override
    protected java.util.List<PaymentMethod> loadItems() {
        return repository.findAllByOrderBySortOrderAscNameAsc();
    }

    @Override
    protected void configureGrid() {
        grid.addColumn(PaymentMethod::getName).setHeader("Name");
        grid.addColumn(m -> m.isCash() ? "Bar (Rückgeld)" : "Extern bezahlt").setHeader("Art");
        grid.addColumn(PaymentMethod::getSortOrder).setHeader("Reihenfolge");
        grid.addColumn(m -> m.isActive() ? "ja" : "nein").setHeader("Aktiv");
    }

    @Override
    protected void buildForm(FormLayout form) {
        TextField name = new TextField("Name (z.B. Twint, Karte)");
        IntegerField sort = new IntegerField("Reihenfolge");
        Checkbox active = new Checkbox("Aktiv");
        binder.forField(name).asRequired("Name erforderlich").bind(PaymentMethod::getName, PaymentMethod::setName);
        binder.forField(sort).bind(PaymentMethod::getSortOrder, (m, v) -> m.setSortOrder(v == null ? 0 : v));
        binder.forField(active).bind(PaymentMethod::isActive, PaymentMethod::setActive);
        form.add(name, sort, active);
    }

    @Override
    protected void beforeSave(PaymentMethod item) {
        if (item.isCash() && !item.isActive()) {
            throw new IllegalArgumentException("Bar ist vorgegeben und kann nicht deaktiviert werden.");
        }
    }

    /** The cash method is built in; the others can be deleted unless an order used them. */
    @Override
    protected boolean canDelete(PaymentMethod item) {
        return !item.isCash();
    }
}
