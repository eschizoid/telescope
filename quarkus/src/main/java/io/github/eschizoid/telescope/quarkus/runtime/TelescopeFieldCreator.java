package io.github.eschizoid.telescope.quarkus.runtime;

import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.ServiceNeeds;
import io.github.eschizoid.telescope.internal.pairing.EndpointMappers;
import io.quarkus.arc.Arc;
import io.quarkus.arc.BeanCreator;
import io.quarkus.arc.SyntheticCreationalContext;
import java.util.ArrayList;

/**
 * Builds the bean of a {@code @Bridge} field whose rows call a service: the field's mapper, read
 * from the provider the {@code @Bridge} processor generated for it, bound to the one bean of each
 * service the container holds. A service with no bean, or with several, fails the bean's creation
 * naming the field, the row and the service. The container makes one for each creation and hands it
 * the field's bean name as the {@link #NAME} parameter.
 */
public final class TelescopeFieldCreator implements BeanCreator<Object> {

  /** The parameter holding the bean's name, the field as its class writes it. */
  public static final String NAME = "name";

  /** Made by the bean the container generates for each field. */
  public TelescopeFieldCreator() {}

  @Override
  public Object create(final SyntheticCreationalContext<Object> context) {
    return bound((String) context.getParams().get(NAME));
  }

  private static Object bound(final String name) {
    final var loader = Thread.currentThread().getContextClassLoader();
    for (final var provider : BridgeRegistry.serviceFields(loader)) {
      if (!BridgeRegistry.beanName(provider).equals(name)) continue;
      final var field = provider.field();
      final var services = provider.services();
      final var values = new Object[services.size()];
      for (var i = 0; i < values.length; i++) {
        final var service = services.get(i);
        final var found = Arc.container().select(service);
        if (found.isUnsatisfied() || found.isAmbiguous()) {
          final var need = ServiceNeeds.needOf(field, service);
          final var row = need == null ? null : need.row();
          final var in = need == null ? null : need.in();
          if (found.isUnsatisfied()) throw new IllegalStateException(
            EndpointMappers.serviceBeanMissing(name, service.getName(), row, in, true)
          );
          final var names = new ArrayList<String>();
          for (final var handle : found.handles()) {
            final var bean = handle.getBean();
            names.add(bean.getName() != null ? bean.getName() : bean.getBeanClass().getName());
          }
          names.sort(null);
          throw new IllegalStateException(
            EndpointMappers.serviceBeansAmbiguous(name, service.getName(), row, in, names)
          );
        }
        values[i] = found.get();
      }
      return ServiceNeeds.withServices(field, values);
    }
    throw new IllegalStateException(
      "No @Bridge field provider for the bean " + name + " is registered; re-run the @Bridge processor"
    );
  }
}
