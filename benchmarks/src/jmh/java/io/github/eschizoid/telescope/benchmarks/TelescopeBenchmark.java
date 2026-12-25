package io.github.eschizoid.telescope.benchmarks;

import io.github.eschizoid.telescope.Telescope;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;

/**
 * A field three objects down updated through a path, on records and on beans, against the same copy
 * written by hand.
 *
 * <ul>
 *   <li>{@code reflectionFieldUpdate}: {@code Telescope.of(X.class).field(X::y)...}, each step's
 *       getter decoded from its method reference when the path is built.
 *   <li>{@code lensConstantUpdate}: {@code Telescope.of(X.class).field(getter, setter)} constants,
 *       a getter and a setter written by hand as the {@code @Focus} processor writes them.
 *   <li>{@code ofBeanFieldUpdate}: {@code Telescope.ofBean(...)} over a mutable bean mirror of the
 *       same tree, rebuilt level by level.
 *   <li>{@code handRolledCopyUpdate} and {@code handRolledBeanCopyUpdate}: the copies written by
 *       hand. No change to telescope moves them, so they are the controls a run is read against.
 * </ul>
 *
 * <p>The tree is {@code Company -> Department -> Address}, and every row upper-cases {@code
 * Address::city}.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=TelescopeBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class TelescopeBenchmark {

  public record Address(String city, String zip) {}

  public record Department(String name, int headcount, Address address) {}

  public record Company(String name, Department department) {}

  public static final class AddressBean {

    private String city;
    private String zip;

    public String getCity() {
      return city;
    }

    public String getZip() {
      return zip;
    }

    public void setCity(final String city) {
      this.city = city;
    }

    public void setZip(final String zip) {
      this.zip = zip;
    }
  }

  public static final class DepartmentBean {

    private String name;
    private int headcount;
    private AddressBean address;

    public String getName() {
      return name;
    }

    public int getHeadcount() {
      return headcount;
    }

    public AddressBean getAddress() {
      return address;
    }

    public void setName(final String name) {
      this.name = name;
    }

    public void setHeadcount(final int headcount) {
      this.headcount = headcount;
    }

    public void setAddress(final AddressBean address) {
      this.address = address;
    }
  }

  public static final class CompanyBean {

    private String name;
    private DepartmentBean department;

    public String getName() {
      return name;
    }

    public DepartmentBean getDepartment() {
      return department;
    }

    public void setName(final String name) {
      this.name = name;
    }

    public void setDepartment(final DepartmentBean department) {
      this.department = department;
    }
  }

  private Company company;
  private CompanyBean companyBean;

  // Built with method references, each getter decoded when the path is built.
  private Telescope<Company, String> reflectionCity;

  // Explicit getter and setter pairs, as the @Focus processor writes them.
  private Telescope<Company, String> lensCity;

  // The bean mirror, rebuilt level by level.
  private Telescope<CompanyBean, String> ofBeanCity;

  @Setup
  public void setup() {
    company = new Company("Acme", new Department("Platform", 12, new Address("nyc", "10001")));
    reflectionCity = Telescope.of(Company.class)
      .field(Company::department)
      .field(Department::address)
      .field(Address::city);
    final Telescope<Company, Department> companyDepartment = Telescope.of(Company.class).field(
      Company::department,
      (c, d) -> new Company(c.name(), d)
    );
    final Telescope<Department, Address> departmentAddress = Telescope.of(Department.class).field(
      Department::address,
      (d, a) -> new Department(d.name(), d.headcount(), a)
    );
    final Telescope<Address, String> addressCity = Telescope.of(Address.class).field(Address::city, (a, city) ->
      new Address(city, a.zip())
    );
    lensCity = companyDepartment.then(departmentAddress).then(addressCity);

    final var addr = new AddressBean();
    addr.setCity("nyc");
    addr.setZip("10001");
    final var dept = new DepartmentBean();
    dept.setName("Platform");
    dept.setHeadcount(12);
    dept.setAddress(addr);
    companyBean = new CompanyBean();
    companyBean.setName("Acme");
    companyBean.setDepartment(dept);
    ofBeanCity = Telescope.ofBean(CompanyBean.class)
      .field(CompanyBean::getDepartment)
      .field(DepartmentBean::getAddress)
      .field(AddressBean::getCity);
  }

  @Benchmark
  public void reflectionFieldUpdate(final Blackhole bh) {
    bh.consume(reflectionCity.update(company, String::toUpperCase));
  }

  @Benchmark
  public void lensConstantUpdate(final Blackhole bh) {
    bh.consume(lensCity.update(company, String::toUpperCase));
  }

  @Benchmark
  public void handRolledCopyUpdate(final Blackhole bh) {
    final var d = company.department();
    final var a = d.address();
    final var updated = new Company(
      company.name(),
      new Department(d.name(), d.headcount(), new Address(a.city().toUpperCase(), a.zip()))
    );
    bh.consume(updated);
  }

  @Benchmark
  public void ofBeanFieldUpdate(final Blackhole bh) {
    bh.consume(ofBeanCity.update(companyBean, String::toUpperCase));
  }

  @Benchmark
  public void handRolledBeanCopyUpdate(final Blackhole bh) {
    final var src = companyBean.getDepartment().getAddress();
    final var addr = new AddressBean();
    addr.setCity(src.getCity().toUpperCase());
    addr.setZip(src.getZip());
    final var dept = new DepartmentBean();
    dept.setName(companyBean.getDepartment().getName());
    dept.setHeadcount(companyBean.getDepartment().getHeadcount());
    dept.setAddress(addr);
    final var out = new CompanyBean();
    out.setName(companyBean.getName());
    out.setDepartment(dept);
    bh.consume(out);
  }
}
