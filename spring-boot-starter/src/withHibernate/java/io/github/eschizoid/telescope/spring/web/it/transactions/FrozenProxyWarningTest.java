package io.github.eschizoid.telescope.spring.web.it.transactions;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.aop.config.AopConfigUtils;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/**
 * An application whose proxy creator freezes every proxy it makes, so no advice can be added to a
 * transactional controller's: each mapped handler that declares a transaction is named in a warning
 * at startup, saying its response is mapped after the transaction ends and why.
 */
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(
  classes = FrozenProxyWarningTest.App.class,
  webEnvironment = WebEnvironment.MOCK,
  properties = "spring.jpa.open-in-view=false"
)
class FrozenProxyWarningTest {

  @SpringBootConfiguration
  @EnableAutoConfiguration
  @Import({ MethodTransactions.class, ClassTransactions.class })
  static class App {

    @Bean
    static BeanFactoryPostProcessor frozenProxies() {
      return factory ->
        ((BeanDefinitionRegistry) factory).getBeanDefinition(AopConfigUtils.AUTO_PROXY_CREATOR_BEAN_NAME)
          .getPropertyValues()
          .add("frozen", true);
    }
  }

  @Test
  @DisplayName("a mapped handler whose transaction proxy is frozen is named in a warning, with the reason")
  void aFrozenProxyIsNamed(final CapturedOutput output) {
    assertThat(output.getAll())
      .contains(
        "MethodTransactions#change declares a transaction, and its response is mapped after the transaction" +
          " ends, because its proxy's configuration is frozen."
      )
      .contains("ClassTransactions#change declares a transaction")
      .contains("MethodTransactions#orders declares a transaction");
  }
}
