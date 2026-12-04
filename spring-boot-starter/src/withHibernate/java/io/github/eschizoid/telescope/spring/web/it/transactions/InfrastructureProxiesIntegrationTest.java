package io.github.eschizoid.telescope.spring.web.it.transactions;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;

/**
 * Handlers declaring their own transaction, proxied by the proxy creator transaction management
 * registers when no AspectJ proxy creator is configured, which takes infrastructure advisors only.
 */
@SpringBootTest(
  classes = Applications.Standard.class,
  webEnvironment = WebEnvironment.RANDOM_PORT,
  properties = { "spring.jpa.open-in-view=false", "spring.aop.auto=false" }
)
class InfrastructureProxiesIntegrationTest extends InTransactionContract {

  @Override
  String prefix() {
    return "/method";
  }
}
