package io.github.eschizoid.telescope.spring.smoke;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import java.util.ArrayList;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Starts the auto-configurations the starter's jar lists in its {@code AutoConfiguration.imports},
 * read the way Spring Boot reads them, in a servlet web context with every jar on the module path.
 * A handler maps its answer through an injected mapper, another has a value refused, and the run
 * exits non-zero unless the first answers the mapped type and the second the starter's 422. With
 * {@code full}, telescope-jackson is on the path too, and its module must be installed.
 */
public final class ModuleSmoke {

  private ModuleSmoke() {}

  public record Account(String id, String name, String passwordHash) {}

  public record AccountView(String id, String name) {}

  @Configuration(proxyBeanMethods = false)
  @EnableWebMvc
  public static class Mvc {

    @Bean
    public ForwardMapper<Account, AccountView> accountView() {
      return Telescope.mapperForward(Account.class, AccountView.class);
    }
  }

  @RestController
  public static class AccountController {

    private final ForwardMapper<Account, AccountView> view;

    public AccountController(final ForwardMapper<Account, AccountView> view) {
      this.view = view;
    }

    @GetMapping("/accounts/{id}")
    public AccountView account(@PathVariable("id") final String id) {
      return view.forward(new Account(id, "Ada", "secret-hash"));
    }

    @GetMapping("/refused")
    public AccountView refused() {
      throw new RefusedValueException("sku", "no product with SKU MUG-9");
    }
  }

  public static void main(final String[] args) throws Exception {
    final var full = args.length > 0 && args[0].equals("full");
    if (!ModuleSmoke.class.getModule().isNamed()) throw new AssertionError("expected to run on the module path");
    final var starter = AccountView.class.getModule().getLayer().findModule("io.github.eschizoid.telescope.spring");
    if (starter.isEmpty() || !starter.get().isNamed()) throw new AssertionError(
      "expected the starter as a named module"
    );

    final var listed = new ArrayList<String>();
    for (final var name : ImportCandidates.load(AutoConfiguration.class, ModuleSmoke.class.getClassLoader())) {
      if (name.startsWith("io.github.eschizoid.telescope.")) listed.add(name);
    }
    if (!listed.contains("io.github.eschizoid.telescope.spring.web.TelescopeWebMvcAutoConfiguration")) {
      throw new AssertionError("the starter's AutoConfiguration.imports was not found: " + listed);
    }

    try (final var context = new AnnotationConfigWebApplicationContext()) {
      context.setServletContext(new MockServletContext());
      for (final var name : listed) context.register(Class.forName(name));
      context.register(Mvc.class, AccountController.class);
      context.refresh();
      final var mvc = MockMvcBuilders.webAppContextSetup(context).build();

      final var account = body(mvc, "/accounts/7", 200);
      if (!account.equals("{\"id\":\"7\",\"name\":\"Ada\"}")) throw new AssertionError(
        "/accounts/7: unexpected body " + account
      );
      final var refused = body(mvc, "/refused", 422);
      if (!refused.contains("\"field\":\"sku\"")) throw new AssertionError("/refused: unexpected body " + refused);
      // The full run puts telescope-jackson on the path, and the starter's configuration installs
      // its module; the bare run leaves it off, and the configuration steps aside.
      if (context.containsBean("telescopeModule") != full) throw new AssertionError(
        "expected the telescopeModule bean " + (full ? "with" : "without") + " telescope-jackson on the path"
      );
      System.out.println("module-path smoke (" + (full ? "full" : "bare") + "): ok");
    }
  }

  private static String body(final MockMvc mvc, final String path, final int status) throws Exception {
    final var response = mvc.perform(get(path)).andReturn().getResponse();
    if (response.getStatus() != status) throw new AssertionError(
      path + ": expected " + status + ", answered " + response.getStatus() + " " + response.getContentAsString()
    );
    return response.getContentAsString();
  }
}
