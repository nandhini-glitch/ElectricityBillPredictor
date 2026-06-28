import java.io.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
/**
 * Electricity Bill Predictor System
 * ---------------------------------
 * Single-file Java console app demonstrating:
 *   - OOP (Customer, Reading, Bill, TariffCalculator, BillPredictor, BillingService)
 *   - ArrayList for in-memory collections
 *   - File handling (CSV persistence in ./data/)
 *   - Exception handling (custom BillingException + try/catch/finally)
 *
 * Compile:  javac ElectricityBillPredictor.java
 * Run:      java  ElectricityBillPredictor
 */
public class ElectricityBillPredictor {
    // ===================== Domain Models =====================
    static class Customer {
        private final String id;
        private String name;
        private String address;
        private String phone;
        Customer(String id, String name, String address, String phone) {
            this.id = id;
            this.name = name;
            this.address = address;
            this.phone = phone;
        }
        public String getId()      { return id; }
        public String getName()    { return name; }
        public String getAddress() { return address; }
        public String getPhone()   { return phone; }
        public String toCsv() {
            return escape(id) + "," + escape(name) + "," + escape(address) + "," + escape(phone);
        }
        public static Customer fromCsv(String line) {
            String[] p = splitCsv(line, 4);
            return new Customer(p[0], p[1], p[2], p[3]);
        }
        @Override
        public String toString() {
            return String.format("ID=%s | %s | %s | %s", id, name, address, phone);
        }
    }
    static class Reading {
        private final String customerId;
        private final String month;   // YYYY-MM
        private final double units;   // units consumed this month
        Reading(String customerId, String month, double units) {
            this.customerId = customerId;
            this.month = month;
            this.units = units;
        }
        public String getCustomerId() { return customerId; }
        public String getMonth()      { return month; }
        public double getUnits()      { return units; }
        public String toCsv() {
            return escape(customerId) + "," + escape(month) + "," + units;
        }
        public static Reading fromCsv(String line) {
            String[] p = splitCsv(line, 3);
            return new Reading(p[0], p[1], Double.parseDouble(p[2]));
        }
    }
    static class Bill {
        final String customerId;
        final String month;
        final double units;
        final double energyCharge;
        final double fixedCharge;
        final double tax;
        final double total;
        Bill(String customerId, String month, double units,
             double energyCharge, double fixedCharge, double tax, double total) {
            this.customerId = customerId;
            this.month = month;
            this.units = units;
            this.energyCharge = energyCharge;
            this.fixedCharge = fixedCharge;
            this.tax = tax;
            this.total = total;
        }
    }
    // ===================== Exceptions =====================
    static class BillingException extends Exception {
        BillingException(String msg) { super(msg); }
    }
    // ===================== Tariff Calculator =====================
    // Slab structure (illustrative, Indian-style domestic tariff):
    //   0-100 units   : 3.50 / unit
    //   101-200 units : 4.50 / unit
    //   201-400 units : 6.00 / unit
    //   401+ units    : 7.50 / unit
    // Fixed charge: 50.00 per month
    // Tax: 8% on (energy + fixed)
    static class TariffCalculator {
        static final double FIXED_CHARGE = 50.0;
        static final double TAX_RATE     = 0.08;
        static Bill calculate(String customerId, String month, double units) throws BillingException {
            if (units < 0) throw new BillingException("Units cannot be negative: " + units);
            double remaining = units;
            double energy = 0;
            double slab1 = Math.min(remaining, 100); energy += slab1 * 3.50; remaining -= slab1;
            if (remaining > 0) {
                double slab2 = Math.min(remaining, 100); energy += slab2 * 4.50; remaining -= slab2;
            }
            if (remaining > 0) {
                double slab3 = Math.min(remaining, 200); energy += slab3 * 6.00; remaining -= slab3;
            }
            if (remaining > 0) {
                energy += remaining * 7.50;
            }
            double tax = (energy + FIXED_CHARGE) * TAX_RATE;
            double total = energy + FIXED_CHARGE + tax;
            return new Bill(customerId, month, units, energy, FIXED_CHARGE, tax, total);
        }
    }
    // ===================== Predictor =====================
    // Uses simple linear regression on (monthIndex, units) over history.
    // Falls back to plain average when fewer than 2 points exist.
    static class BillPredictor {
        static double predictNextUnits(List<Reading> history) throws BillingException {
            if (history == null || history.isEmpty())
                throw new BillingException("No history available to predict.");
            List<Reading> sorted = new ArrayList<>(history);
            sorted.sort(Comparator.comparing(Reading::getMonth));
            int n = sorted.size();
            if (n == 1) return sorted.get(0).getUnits();
            double sumX = 0, sumY = 0, sumXY = 0, sumX2 = 0;
            for (int i = 0; i < n; i++) {
                double x = i + 1;
                double y = sorted.get(i).getUnits();
                sumX += x; sumY += y; sumXY += x * y; sumX2 += x * x;
            }
            double denom = n * sumX2 - sumX * sumX;
            if (denom == 0) return sumY / n;
            double slope = (n * sumXY - sumX * sumY) / denom;
            double intercept = (sumY - slope * sumX) / n;
            double next = intercept + slope * (n + 1);
            return Math.max(0, next);
        }
    }
    // ===================== File-backed Repository =====================
    static class BillingService {
        private static final String DATA_DIR        = "data";
        private static final String CUSTOMERS_FILE  = DATA_DIR + File.separator + "customers.csv";
        private static final String READINGS_FILE   = DATA_DIR + File.separator + "readings.csv";
        private static final String REPORT_FILE     = DATA_DIR + File.separator + "report.txt";
        private final List<Customer> customers = new ArrayList<>();
        private final List<Reading>  readings  = new ArrayList<>();
        BillingService() {
            new File(DATA_DIR).mkdirs();
            loadCustomers();
            loadReadings();
        }
        // ---- Customer ops ----
        void addCustomer(Customer c) throws BillingException {
            for (Customer existing : customers) {
                if (existing.getId().equalsIgnoreCase(c.getId()))
                    throw new BillingException("Customer ID already exists: " + c.getId());
            }
            customers.add(c);
            saveCustomers();
        }
        Customer findCustomer(String id) throws BillingException {
            for (Customer c : customers)
                if (c.getId().equalsIgnoreCase(id)) return c;
            throw new BillingException("Customer not found: " + id);
        }
        List<Customer> listCustomers() { return Collections.unmodifiableList(customers); }
        // ---- Reading ops ----
        void addReading(Reading r) throws BillingException {
            findCustomer(r.getCustomerId()); // throws if missing
            for (Reading existing : readings) {
                if (existing.getCustomerId().equalsIgnoreCase(r.getCustomerId())
                        && existing.getMonth().equals(r.getMonth())) {
                    throw new BillingException("Reading for " + r.getMonth() + " already exists.");
                }
            }
            readings.add(r);
            saveReadings();
        }
        List<Reading> historyFor(String customerId) {
            List<Reading> out = new ArrayList<>();
            for (Reading r : readings)
                if (r.getCustomerId().equalsIgnoreCase(customerId)) out.add(r);
            out.sort(Comparator.comparing(Reading::getMonth));
            return out;
        }
        // ---- Report ----
        void writeReport() throws IOException {
            DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
            try (PrintWriter pw = new PrintWriter(new FileWriter(REPORT_FILE))) {
                pw.println("============================================");
                pw.println(" Electricity Bill Predictor - Report");
                pw.println(" Generated: " + LocalDate.now().format(DateTimeFormatter.ISO_DATE));
                pw.println("============================================");
                pw.println();
                pw.println("Customers: " + customers.size());
                for (Customer c : customers) {
                    pw.println("\n--- " + c + " ---");
                    List<Reading> h = historyFor(c.getId());
                    if (h.isEmpty()) { pw.println("  (no readings)"); continue; }
                    double total = 0;
                    for (Reading r : h) {
                        try {
                            Bill b = TariffCalculator.calculate(c.getId(), r.getMonth(), r.getUnits());
                            pw.printf("  %s | %.2f units | bill = %.2f%n", r.getMonth(), r.getUnits(), b.total);
                            total += b.total;
                        } catch (BillingException e) {
                            pw.println("  " + r.getMonth() + " | ERROR: " + e.getMessage());
                        }
                    }
                    pw.printf("  TOTAL BILLED: %.2f%n", total);
                    try {
                        double next = BillPredictor.predictNextUnits(h);
                        Bill nb = TariffCalculator.calculate(c.getId(), "NEXT", next);
                        pw.printf("  PREDICTED NEXT MONTH: %.2f units => bill %.2f%n", next, nb.total);
                    } catch (BillingException ignored) {}
                }
            }
        }
        String getReportPath() { return REPORT_FILE; }
        // ---- Persistence ----
        private void loadCustomers() {
            File f = new File(CUSTOMERS_FILE);
            if (!f.exists()) return;
            try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.trim().isEmpty()) continue;
                    try { customers.add(Customer.fromCsv(line)); }
                    catch (Exception e) { System.err.println("Skipping bad customer row: " + line); }
                }
            } catch (IOException e) {
                System.err.println("Failed to load customers: " + e.getMessage());
            }
        }
        private void saveCustomers() {
            try (PrintWriter pw = new PrintWriter(new FileWriter(CUSTOMERS_FILE))) {
                for (Customer c : customers) pw.println(c.toCsv());
            } catch (IOException e) {
                System.err.println("Failed to save customers: " + e.getMessage());
            }
        }
        private void loadReadings() {
            File f = new File(READINGS_FILE);
            if (!f.exists()) return;
            try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.trim().isEmpty()) continue;
                    try { readings.add(Reading.fromCsv(line)); }
                    catch (Exception e) { System.err.println("Skipping bad reading row: " + line); }
                }
            } catch (IOException e) {
                System.err.println("Failed to load readings: " + e.getMessage());
            }
        }
        private void saveReadings() {
            try (PrintWriter pw = new PrintWriter(new FileWriter(READINGS_FILE))) {
                for (Reading r : readings) pw.println(r.toCsv());
            } catch (IOException e) {
                System.err.println("Failed to save readings: " + e.getMessage());
            }
        }
    }
    // ===================== CSV helpers =====================
    private static String escape(String s) {
        if (s == null) return "";
        String t = s.replace("\\", "\\\\").replace(",", "\\c").replace("\n", "\\n");
        return t;
    }
    private static String unescape(String s) {
        return s.replace("\\n", "\n").replace("\\c", ",").replace("\\\\", "\\");
    }
    private static String[] splitCsv(String line, int expected) {
        String[] raw = line.split(",", -1);
        if (raw.length < expected)
            throw new IllegalArgumentException("Malformed row: " + line);
        String[] out = new String[expected];
        for (int i = 0; i < expected; i++) out[i] = unescape(raw[i]);
        return out;
    }
    // ===================== Console UI =====================
    private static final Scanner SC = new Scanner(System.in);
    private static final BillingService SERVICE = new BillingService();
    public static void main(String[] args) {
        System.out.println("=========================================");
        System.out.println("  Electricity Bill Predictor System");
        System.out.println("=========================================");
        boolean running = true;
        while (running) {
            printMenu();
            String choice = SC.nextLine().trim();
            try {
                switch (choice) {
                    case "1": registerCustomer(); break;
                    case "2": enterReading();     break;
                    case "3": calculateBill();    break;
                    case "4": showHistory();      break;
                    case "5": predictNext();      break;
                    case "6": generateReport();   break;
                    case "7": listAllCustomers(); break;
                    case "0": running = false;    break;
                    default:  System.out.println("Invalid option.");
                }
            } catch (BillingException e) {
                System.out.println("[Error] " + e.getMessage());
            } catch (Exception e) {
                System.out.println("[Unexpected] " + e.getMessage());
            }
            System.out.println();
        }
        System.out.println("Goodbye.");
    }
    private static void printMenu() {
        System.out.println("\n--- Menu ---");
        System.out.println("1. Register customer");
        System.out.println("2. Enter monthly reading");
        System.out.println("3. Calculate bill for a month");
        System.out.println("4. Show usage history");
        System.out.println("5. Predict next month's bill");
        System.out.println("6. Generate report file");
        System.out.println("7. List all customers");
        System.out.println("0. Exit");
        System.out.print("Choose: ");
    }
    private static void registerCustomer() throws BillingException {
        System.out.print("Customer ID: ");      String id      = SC.nextLine().trim();
        System.out.print("Name: ");             String name    = SC.nextLine().trim();
        System.out.print("Address: ");          String address = SC.nextLine().trim();
        System.out.print("Phone: ");            String phone   = SC.nextLine().trim();
        if (id.isEmpty() || name.isEmpty()) throw new BillingException("ID and Name are required.");
        SERVICE.addCustomer(new Customer(id, name, address, phone));
        System.out.println("Customer registered.");
    }
    private static void enterReading() throws BillingException {
        System.out.print("Customer ID: ");  String id = SC.nextLine().trim();
        System.out.print("Month (YYYY-MM): "); String month = SC.nextLine().trim();
        if (!month.matches("\\d{4}-\\d{2}")) throw new BillingException("Invalid month format. Use YYYY-MM.");
        System.out.print("Units consumed: ");
        double units;
        try { units = Double.parseDouble(SC.nextLine().trim()); }
        catch (NumberFormatException e) { throw new BillingException("Units must be a number."); }
        SERVICE.addReading(new Reading(id, month, units));
        Bill b = TariffCalculator.calculate(id, month, units);
        System.out.printf("Reading saved. Bill for %s: %.2f%n", month, b.total);
    }
    private static void calculateBill() throws BillingException {
        System.out.print("Customer ID: ");  String id = SC.nextLine().trim();
        System.out.print("Month (YYYY-MM): "); String month = SC.nextLine().trim();
        Customer c = SERVICE.findCustomer(id);
        Reading match = null;
        for (Reading r : SERVICE.historyFor(id))
            if (r.getMonth().equals(month)) { match = r; break; }
        if (match == null) throw new BillingException("No reading for " + month);
        Bill b = TariffCalculator.calculate(id, month, match.getUnits());
        System.out.println("Customer: " + c.getName());
        System.out.printf("Month: %s  |  Units: %.2f%n", month, match.getUnits());
        System.out.printf("Energy charge: %.2f%n", b.energyCharge);
        System.out.printf("Fixed charge : %.2f%n", b.fixedCharge);
        System.out.printf("Tax (8%%)     : %.2f%n", b.tax);
        System.out.printf("TOTAL        : %.2f%n", b.total);
    }
    private static void showHistory() throws BillingException {
        System.out.print("Customer ID: ");  String id = SC.nextLine().trim();
        Customer c = SERVICE.findCustomer(id);
        List<Reading> h = SERVICE.historyFor(id);
        System.out.println("History for " + c.getName() + ":");
        if (h.isEmpty()) { System.out.println("  (no readings)"); return; }
        for (Reading r : h) {
            Bill b = TariffCalculator.calculate(id, r.getMonth(), r.getUnits());
            System.out.printf("  %s | %.2f units | bill %.2f%n", r.getMonth(), r.getUnits(), b.total);
        }
    }
    private static void predictNext() throws BillingException {
        System.out.print("Customer ID: ");  String id = SC.nextLine().trim();
        SERVICE.findCustomer(id);
        List<Reading> h = SERVICE.historyFor(id);
        double units = BillPredictor.predictNextUnits(h);
        Bill b = TariffCalculator.calculate(id, "NEXT", units);
        System.out.printf("Predicted units : %.2f%n", units);
        System.out.printf("Predicted bill  : %.2f%n", b.total);
    }
    private static void generateReport() {
        try {
            SERVICE.writeReport();
            System.out.println("Report written to " + SERVICE.getReportPath());
        } catch (IOException e) {
            System.out.println("[Error] Could not write report: " + e.getMessage());
        }
    }
    private static void listAllCustomers() {
        List<Customer> all = SERVICE.listCustomers();
        if (all.isEmpty()) { System.out.println("No customers."); return; }
        for (Customer c : all) System.out.println("  " + c);
    }
}