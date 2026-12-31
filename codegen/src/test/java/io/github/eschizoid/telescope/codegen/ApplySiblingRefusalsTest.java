package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A key that names no held element answers for what lies below it, never for the properties beside
 * its collection: those are worked out and named too, on both paths, whatever refuses them.
 */
class ApplySiblingRefusalsTest {

  private static JavaFileObject[] model() {
    return new JavaFileObject[] {
      ProcessorHarness.source(
        "sib.Model",
        """
        package sib;

        import io.github.eschizoid.telescope.conversion.RefusedValueException;
        import java.time.ZoneId;
        import java.util.*;

        public final class Model {
          private Model() {}

          public static class Device {
            private Long id;
            private String name;
            public Long getId() { return id; }
            public void setId(Long v) { id = v; }
            public String getName() { return name; }
            public void setName(String v) { name = v; }
            @Override public String toString() { return id + ":" + name; }
          }

          public static class Settings {
            private List<Device> devices = new ArrayList<>();
            private ZoneId zone;
            private String plan;
            private int volume;
            public List<Device> getDevices() { return devices; }
            public void setDevices(List<Device> v) { devices = v; }
            public ZoneId getZone() { return zone; }
            public void setZone(ZoneId v) { zone = v; }
            public String getPlan() { return plan; }
            public void setPlan(String v) { plan = v; }
            public int getVolume() { return volume; }
            public void setVolume(int v) { volume = v; }
            @Override public String toString() { return devices + " " + zone + " " + plan + " " + volume; }
          }

          public record DeviceEdit(Long id, String name) {}

          public record SettingsChanges(List<DeviceEdit> devices, String zone, String plan, String volume) {}

          public static final class Zones {
            private Zones() {}

            public static ZoneId zone(final String zone) {
              if (!ZoneId.getAvailableZoneIds().contains(zone)) throw new RefusedValueException("not a time zone");
              return ZoneId.of(zone);
            }
          }

          public static class Plans {
            public String plan(final SettingsChanges changes) {
              if (!changes.plan().equals("basic")) throw new RefusedValueException("no such plan");
              return changes.plan();
            }
          }
        }
        """
      ),
      ProcessorHarness.source(
        "sib.Mappers",
        """
        package sib;

        import static io.github.eschizoid.telescope.Telescope.apply;

        import io.github.eschizoid.telescope.conversion.Updater;
        import sib.Model.*;

        public interface Mappers {
          Updater<DeviceEdit, Device> DEVICE = apply(DeviceEdit.class).to(Device.class).matching(Device::getId);

          Updater<SettingsChanges, Settings> SETTINGS = apply(SettingsChanges.class)
            .to(Settings.class)
            .each(Settings::getDevices, DEVICE)
            .set(Settings::getZone)
            .from(SettingsChanges::zone, Zones::zone)
            .set(Settings::getPlan)
            .fromService(Plans::plan)
            .ignoring(SettingsChanges::plan);
        }
        """
      ),
      ProcessorHarness.source(
        "sib.Scenarios",
        """
        package sib;

        import io.github.eschizoid.telescope.conversion.RefusedValueException;
        import java.util.List;
        import sib.Model.*;

        public final class Scenarios {
          private Scenarios() {}

          public static String all() {
            final var phone = new Device();
            phone.setId(1L);
            phone.setName("phone");
            final var settings = new Settings();
            settings.getDevices().add(phone);
            final var before = settings.toString();
            final var changes = new SettingsChanges(
              List.of(new DeviceEdit(7L, "tablet"), new DeviceEdit(8L, "watch")),
              "Mars/Olympus",
              "gold",
              "loud"
            );
            try {
              Mappers.SETTINGS.with(new Plans()).update(settings, changes);
              return "written " + settings;
            } catch (RefusedValueException e) {
              final var out = new StringBuilder(e.getMessage());
              for (final var problem : e.problems()) out.append("\\n").append(problem.field()).append(" = ").append(problem.reason());
              return out + "\\nunchanged " + before.equals(settings.toString());
            }
          }
        }
        """
      ),
    };
  }

  private static ApplyColumns columns;

  private static String run(final String method) {
    if (columns == null) columns = new ApplyColumns(model());
    final var runtime = ApplyColumns.run(columns.runtime, "sib.Scenarios", method);
    assertEquals(runtime, ApplyColumns.run(columns.generated, "sib.Scenarios", method), "both paths agree");
    return runtime;
  }

  @Test
  @DisplayName(
    "unknown elements, a refused step, a refused bean and refused text on one object are all named, the bean's refusal of the whole last"
  )
  void allNamed() {
    assertEquals(
      """
      Mappers.SETTINGS could not change the Settings: 5 values are wrong

        FIELD          REASON
        devices[0].id  unknown
        devices[1].id  unknown
        zone           not a time zone
        volume         not a number
        (the whole)    no such plan
      devices[0].id = unknown
      devices[1].id = unknown
      zone = not a time zone
      volume = not a number
      null = no such plan
      unchanged true""",
      run("all")
    );
  }
}
