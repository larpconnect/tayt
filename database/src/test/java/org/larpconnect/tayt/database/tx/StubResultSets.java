package org.larpconnect.tayt.database.tx;

import static java.util.Objects.requireNonNull;

import com.google.common.collect.ImmutableMap;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Factory for lightweight column-map-backed {@link ResultSet} stubs in Layer 1 repository tests.
 */
public final class StubResultSets {
  private StubResultSets() {}

  /**
   * Creates a {@link ResultSet} stub serving column values from {@code columns} by column label.
   *
   * @param columns immutable mapping from column label to typed column value
   * @return proxy {@link ResultSet} backed by {@code columns}
   */
  public static ResultSet fromMap(Map<String, Object> columns) {
    return (ResultSet)
        Proxy.newProxyInstance(
            ResultSet.class.getClassLoader(),
            new Class<?>[] {ResultSet.class},
            new ColumnMapHandler(ImmutableMap.copyOf(columns)));
  }

  private static final class ColumnMapHandler implements InvocationHandler {
    private final ImmutableMap<String, Object> columns;

    private ColumnMapHandler(ImmutableMap<String, Object> columns) {
      this.columns = columns;
    }

    @Override
    public @Nullable Object invoke(
        Object proxy, Method method, @Nullable Object @Nullable [] args) {
      return switch (method.getName()) {
        case "getObject" -> readObject(args);
        case "getString" -> readString(args);
        case "getBoolean" -> readBoolean(args);
        case "getInt" -> readInt(args);
        case "toString" -> "StubResultSet" + columns;
        case "hashCode" -> System.identityHashCode(proxy);
        case "equals" -> sameProxy(args);
        default ->
            throw new UnsupportedOperationException(
                "Unsupported ResultSet method in test stub: " + method.getName());
      };
    }

    private boolean sameProxy(@Nullable Object @Nullable [] args) {
      return args != null
          && args.length == 1
          && args[0] != null
          && Proxy.isProxyClass(args[0].getClass())
          && Proxy.getInvocationHandler(args[0]).equals(this);
    }

    private @Nullable Object readObject(@Nullable Object @Nullable [] args) {
      if (args == null || args.length != 2) {
        throw new UnsupportedOperationException("Expected getObject(String, Class)");
      }
      var label = (String) requireNonNull(args[0], "column label must not be null");
      var targetType = (Class<?>) requireNonNull(args[1], "target type must not be null");
      var value = columns.get(label);
      return value == null ? null : targetType.cast(value);
    }

    private @Nullable String readString(@Nullable Object @Nullable [] args) {
      if (args == null || args.length != 1) {
        throw new UnsupportedOperationException("Expected getString(String)");
      }
      var label = (String) requireNonNull(args[0], "column label must not be null");
      return (String) columns.get(label);
    }

    private boolean readBoolean(@Nullable Object @Nullable [] args) {
      if (args == null || args.length != 1) {
        throw new UnsupportedOperationException("Expected getBoolean(String)");
      }
      var label = (String) requireNonNull(args[0], "column label must not be null");
      return Boolean.TRUE.equals(columns.get(label));
    }

    private int readInt(@Nullable Object @Nullable [] args) {
      if (args == null || args.length != 1) {
        throw new UnsupportedOperationException("Expected getInt(String)");
      }
      var label = (String) requireNonNull(args[0], "column label must not be null");
      var value = columns.get(label);
      return value == null ? 0 : ((Number) value).intValue();
    }
  }
}
