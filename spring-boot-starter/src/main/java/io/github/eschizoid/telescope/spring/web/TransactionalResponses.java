package io.github.eschizoid.telescope.spring.web;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.lang.reflect.Method;
import org.springframework.aop.Advisor;
import org.springframework.aop.Pointcut;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.scope.ScopedObject;
import org.springframework.aop.support.AopUtils;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.beans.factory.FactoryBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.annotation.MergedAnnotations;
import org.springframework.core.annotation.MergedAnnotations.SearchStrategy;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.config.TransactionManagementConfigUtils;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.util.ClassUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Places {@link MappingInsideTransaction} immediately inside the transaction advice of every proxy
 * whose class has a mapped handler method, so a mapped response is mapped while the transaction is
 * open. The advice goes in by its position in the proxy's chain, next to the transaction
 * interceptor, so where it runs does not depend on the order the transaction advisor declares, nor
 * on how advisors of equal order are sorted. A bean no transaction advice proxies is left as it is:
 * its value is mapped where Spring MVC writes it.
 *
 * <p>It runs after the proxy creator, as a post-processor with no order does, and changes only a
 * proxy whose configuration is not frozen. Once every singleton exists it places the advice in a
 * handler's proxy that was created before this post-processor saw the bean, as a proxy handed out
 * through an early reference is. A mapped handler that declares a transaction and still has no
 * place for the advice is logged at {@code WARNING}, naming the method and why: its proxy is
 * frozen, or its transaction is not applied by a proxy, as with {@code mode = ASPECTJ}. A scoped
 * proxy, such as a {@code @RequestScope} controller's, is passed over: each target it hands a call
 * to is a bean of its own, advised when it is created. Its response is mapped after the transaction
 * ends, so a lazy association the response type reads needs the persistence context held open past
 * it. A transaction begun inside the method body cannot be seen from outside it, and is not logged.
 */
final class TransactionalResponses implements BeanPostProcessor, SmartInitializingSingleton {

  private static final Logger LOGGER = System.getLogger(TransactionalResponses.class.getName());

  /** The methods carrying {@link TelescopeResponse}, directly or through a composed annotation. */
  private static final Pointcut MAPPED = new AnnotationMatchingPointcut(null, TelescopeResponse.class, true);

  private final ConfigurableListableBeanFactory beanFactory;
  private final ObjectProvider<TelescopeResponses> responses;

  TransactionalResponses(
    final ConfigurableListableBeanFactory beanFactory,
    final ObjectProvider<TelescopeResponses> responses
  ) {
    this.beanFactory = beanFactory;
    this.responses = responses;
  }

  @Override
  public Object postProcessAfterInitialization(final Object bean, final String beanName) {
    place(bean);
    return bean;
  }

  /**
   * Places the advice in {@code bean}'s proxy, next to its innermost transaction interceptor, where
   * its class has a mapped handler method and the advice is not there yet; answers whether the
   * advice is in place.
   */
  private boolean place(final Object bean) {
    if (!(bean instanceof Advised advised) || advised.isFrozen()) return false;
    final var advisors = advised.getAdvisors();
    for (final var advisor : advisors) if (advisor.getAdvice() instanceof MappingInsideTransaction) return true;
    for (var i = advisors.length - 1; i >= 0; i--) {
      if (!(advisors[i].getAdvice() instanceof TransactionInterceptor transactions)) continue;
      if (!AopUtils.canApply(MAPPED, AopUtils.getTargetClass(bean))) return false;
      final Advisor advisor = new DefaultPointcutAdvisor(
        MAPPED,
        new MappingInsideTransaction(responses.getObject(), transactions.getTransactionAttributeSource())
      );
      advised.addAdvisor(i + 1, advisor);
      return true;
    }
    return false;
  }

  @Override
  public void afterSingletonsInstantiated() {
    if (
      !beanFactory.containsBean(TransactionManagementConfigUtils.TRANSACTION_ADVISOR_BEAN_NAME) &&
      !beanFactory.containsBean(TransactionManagementConfigUtils.TRANSACTION_ASPECT_BEAN_NAME)
    ) return;
    final var declared = new AnnotationTransactionAttributeSource(false);
    for (final var mapping : beanFactory.getBeansOfType(RequestMappingHandlerMapping.class).values()) {
      for (final var handler : mapping.getHandlerMethods().values()) {
        final var method = handler.getMethod();
        if (!MergedAnnotations.from(method, SearchStrategy.TYPE_HIERARCHY).isPresent(TelescopeResponse.class)) continue;
        final var type = ClassUtils.getUserClass(handler.getBeanType());
        if (declared.getTransactionAttribute(method, type) == null) continue;
        final var bean = bean(handler);
        if (bean == null || bean instanceof ScopedObject || place(bean)) continue;
        LOGGER.log(Level.WARNING, () -> unplaced(type, method, bean));
      }
    }
  }

  /**
   * The handler's bean where it exists already: a controller declared lazy and not yet created is
   * advised by the post-processor when it is, and is not created here. A bean a factory bean makes,
   * as a scoped proxy is made, is the object the factory hands out.
   */
  private Object bean(final HandlerMethod handler) {
    if (!(handler.getBean() instanceof String name)) return handler.getBean();
    if (!beanFactory.containsSingleton(name)) return null;
    final var singleton = beanFactory.getSingleton(name);
    return singleton instanceof FactoryBean<?> ? beanFactory.getBean(name) : singleton;
  }

  private static String unplaced(final Class<?> type, final Method method, final Object bean) {
    final String reason;
    if (!(bean instanceof Advised advised)) reason =
      "it is not a proxy, so its transaction is not applied by one, as with mode = ASPECTJ";
    else if (advised.isFrozen()) reason = "its proxy's configuration is frozen";
    else reason = "no transaction interceptor advises its proxy, as with mode = ASPECTJ";
    return (
      type.getSimpleName() +
      "#" +
      method.getName() +
      " declares a transaction, and its response is mapped after the transaction ends, because " +
      reason +
      ". A lazy association the response type reads needs the persistence context open past the" +
      " transaction, as spring.jpa.open-in-view keeps it."
    );
  }
}
