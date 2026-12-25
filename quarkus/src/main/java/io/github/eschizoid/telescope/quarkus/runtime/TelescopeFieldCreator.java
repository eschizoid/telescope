package io.github.eschizoid.telescope.quarkus.runtime;

import io.github.eschizoid.telescope.MapChain;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.ServiceNeeds;
import io.github.eschizoid.telescope.internal.pairing.EndpointMappers;
import io.quarkus.arc.Arc;
import io.quarkus.arc.BeanCreator;
import io.quarkus.arc.SyntheticCreationalContext;
import java.util.ArrayList;

/**
 * Builds the bean of a {@code @Bridge} field: the field's mapper, read from the provider the
 * {@code @Bridge} processor generated for it, bound, where its rows call a service, to the one bean
 * of each service the container holds. A service with no bean, or with several, fails the bean's
 * creation naming the field, the row and the service. The container makes one for each creation and
 * hands it the field's class as the {@link #DECLARING} parameter, the field's name as {@link
 * #FIELD} and the bean's name as {@link #NAME}. The provider is found through the loader of the
 * field's class, whichever thread first uses the bean.
 */
public final class TelescopeFieldCreator implements BeanCreator<Object> {

  /** The parameter holding the class that declares the field. */
  public static final String DECLARING = "declaring";

  /** The parameter holding the field's name. */
  public static final String FIELD = "field";

  /** The parameter holding the bean's name, which a refusal names the field by. */
  public static final String NAME = "name";

  /** Made by the bean the container generates for each field. */
  public TelescopeFieldCreator() {}

  @Override
  public Object create(final SyntheticCreationalContext<Object> context) {
    final var params = context.getParams();
    return bound((Class<?>) params.get(DECLARING), (String) params.get(FIELD), (String) params.get(NAME));
  }

  private static Object bound(final Class<?> declaring, final String fieldName, final String name) {
    final var provider = BridgeRegistry.field(declaring, fieldName);
    if (provider == null) throw new IllegalStateException(
      "No @Bridge field provider for the bean " + name + " is registered; re-run the @Bridge processor"
    );
    final var field = provider.field();
    BridgeRegistry.refuseIfUngenerated(field);
    final var services = provider.services();
    if (services.isEmpty()) return field;
    final var values = new Object[services.size()];
    for (var i = 0; i < values.length; i++) {
      final var service = services.get(i);
      final var found = Arc.container().select(service);
      if (found.isUnsatisfied() || found.isAmbiguous()) {
        final var need = ServiceNeeds.needOf(field, service);
        final var row = need == null ? null : need.row();
        final var in = need == null ? null : need.in();
        final var chain = field instanceof MapChain<?, ?>;
        if (found.isUnsatisfied()) throw new IllegalStateException(
          chain
            ? EndpointMappers.chainServiceBeanMissing(name, service.getName(), row, in, true)
            : EndpointMappers.serviceBeanMissing(name, service.getName(), row, in, true)
        );
        final var names = new ArrayList<String>();
        for (final var handle : found.handles()) {
          final var bean = handle.getBean();
          names.add(bean.getName() != null ? bean.getName() : bean.getBeanClass().getName());
        }
        names.sort(null);
        throw new IllegalStateException(
          chain
            ? EndpointMappers.chainServiceBeansAmbiguous(name, service.getName(), row, in, names)
            : EndpointMappers.serviceBeansAmbiguous(name, service.getName(), row, in, names)
        );
      }
      values[i] = found.get();
    }
    return ServiceNeeds.withServices(field, values);
  }
}
