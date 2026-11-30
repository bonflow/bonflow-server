package ch.bonflow.masterdata;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import ch.bonflow.masterdata.MasterDataDocument.AreaEntry;
import ch.bonflow.masterdata.MasterDataDocument.ArticleEntry;
import ch.bonflow.masterdata.MasterDataDocument.CategoryEntry;
import ch.bonflow.masterdata.MasterDataDocument.PaymentMethodEntry;
import ch.bonflow.masterdata.MasterDataDocument.PrinterEntry;
import ch.bonflow.masterdata.MasterDataDocument.StationEntry;
import ch.bonflow.masterdata.MasterDataDocument.TableEntry;
import org.springframework.stereotype.Service;

/**
 * Sample master data for trying out BonFlow: five areas with tables A1-A8 to E1-E8, payment methods (Bar, Twint), two printers
 * (Buffet, Küche) with one station each, the categories Getränke and Essen and a few articles.
 *
 * <p>It is imported like a file from the master data import: entries are matched by name, existing
 * ones are updated, nothing is deleted. Loading it twice therefore does not duplicate anything.
 */
@Service
public class DemoDataService {

    static final String BUFFET = "Buffet";
    static final String KITCHEN = "Küche";
    static final String DRINKS = "Getränke";
    static final String FOOD = "Essen";

    private final MasterDataTransferService transfer;

    DemoDataService(MasterDataTransferService transfer) {
        this.transfer = transfer;
    }

    /** Imports the sample data. @throws InvalidTransferException if it conflicts with existing data */
    public ImportResult load() {
        MasterDataDocument document = document();
        return transfer.importData(document, Set.of(TransferSection.values()));
    }

    static MasterDataDocument document() {
        String[] letters = {"A", "B", "C", "D", "E"};
        String[] colors = {"#1E88E5", "#43A047", "#FB8C00", "#8E24AA", "#E53935"};
        List<AreaEntry> areas = new ArrayList<>();
        List<TableEntry> tables = new ArrayList<>();
        for (int i = 0; i < letters.length; i++) {
            String area = "Bereich " + letters[i];
            areas.add(new AreaEntry(area, colors[i]));
            for (int n = 1; n <= 8; n++) {
                tables.add(new TableEntry(letters[i] + n, area, true, null));
            }
        }
        return new MasterDataDocument(MasterDataTransferService.FORMAT, MasterDataTransferService.VERSION, null,
                areas, tables,
                List.of(new PrinterEntry(BUFFET, "10.2.1.99", 9100, PrinterProtocol.ESC_POS.name(), 80, true),
                        new PrinterEntry(KITCHEN, "10.2.1.98", 9100, PrinterProtocol.ESC_POS.name(), 80, true)),
                List.of(new StationEntry(BUFFET, true, List.of(BUFFET)),
                        new StationEntry(KITCHEN, true, List.of(KITCHEN))),
                List.of(),
                List.of(new CategoryEntry(List.of(DRINKS), 1, BUFFET, "#0288D1"),
                        new CategoryEntry(List.of(FOOD), 2, KITCHEN, "#EF6C00")),
                articles(),
                List.of(new PaymentMethodEntry("Bar", true, 0, true), new PaymentMethodEntry("Twint", false, 1, true)),
                List.of());
    }

    private static List<ArticleEntry> articles() {
        List<ArticleEntry> articles = new ArrayList<>();
        drink(articles, "Mineral still 3 dl", "3.80");
        drink(articles, "Mineral mit Kohlensäure 3 dl", "3.80");
        drink(articles, "Cola 3 dl", "4.20");
        drink(articles, "Apfelschorle 3 dl", "4.50");
        drink(articles, "Bier 3 dl", "4.80");
        drink(articles, "Bier 5 dl", "6.20");
        drink(articles, "Rotwein 1 dl", "6.50");
        drink(articles, "Weisswein 1 dl", "6.50");
        drink(articles, "Kaffee", "4.20");
        drink(articles, "Espresso", "3.80");
        food(articles, "Tagessuppe", "9.50");
        food(articles, "Caesar Salad", "16.50");
        food(articles, "Pommes frites", "7.50");
        food(articles, "Bratwurst mit Zwiebelsauce", "16.80");
        food(articles, "Cheeseburger", "19.80");
        food(articles, "Wiener Schnitzel mit Pommes", "27.50");
        food(articles, "Rösti mit Spiegelei", "17.50");
        food(articles, "Spaghetti Bolognese", "18.50");
        food(articles, "Tiramisu", "8.50");
        return articles;
    }

    private static void drink(List<ArticleEntry> articles, String name, String price) {
        articles.add(new ArticleEntry(name, null, List.of(DRINKS), new BigDecimal(price), true, null, List.of(), null));
    }

    private static void food(List<ArticleEntry> articles, String name, String price) {
        articles.add(new ArticleEntry(name, null, List.of(FOOD), new BigDecimal(price), true, null, List.of(), null));
    }
}
