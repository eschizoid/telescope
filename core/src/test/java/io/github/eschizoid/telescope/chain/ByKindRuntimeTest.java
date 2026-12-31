package io.github.eschizoid.telescope.chain;

import static io.github.eschizoid.telescope.Telescope.map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code from(FIRST, SECOND, ...)} on the runtime path, where a mapper the types let through only
 * with an unchecked cast is refused by the same rule the processor follows, and each class is
 * dispatched once.
 */
class ByKindRuntimeTest {

  sealed interface Shape permits Circle, Square {}

  record Circle(double radius) implements Shape {}

  record Square(double side) implements Shape {}

  record CircleView(double radius) {}

  record SquareView(double side) {}

  record Drawing(Object view) {}

  record Text(String text) {}

  record Unrelated(String text) {}

  private static final Mapper<Circle, CircleView> CIRCLE = map(Circle.class).to(CircleView.class);
  private static final Mapper<Square, SquareView> SQUARE = map(Square.class).to(SquareView.class);
  private static final Mapper<Text, Unrelated> TEXT = map(Text.class).to(Unrelated.class);

  @Test
  @DisplayName("each shape goes to the mapper of its kind, found once per class")
  void dispatchesByKind() {
    final Mapper<Shape, Drawing> drawing = map(Shape.class).to(Drawing.class).set(Drawing::view).from(CIRCLE, SQUARE);
    assertEquals(new Drawing(new CircleView(1)), drawing.map(new Circle(1)));
    assertEquals(new Drawing(new SquareView(2)), drawing.map(new Square(2)));
    assertEquals(new Drawing(new CircleView(3)), drawing.map(new Circle(3)));
  }

  @Test
  @DisplayName("a mapper of a class that is no case, let through by a cast, is refused by name")
  @SuppressWarnings({ "unchecked", "rawtypes" })
  void aMapperOfNoCase() {
    final Mapper<Circle, CircleView> text = (Mapper) TEXT;
    final Mapper<Shape, Drawing> drawing = map(Shape.class)
      .to(Drawing.class)
      .set(Drawing::view)
      .from(CIRCLE, SQUARE, text);
    final var refused = assertThrows(IllegalStateException.class, () -> drawing.map(new Circle(1)));
    assertTrue(refused.getMessage().contains(": it takes a Text, which is no Shape"), refused::getMessage);
  }

  record Framed(CircleView view) {}

  @Test
  @DisplayName("a mapper making a value the property does not hold, let through by a cast, is refused by name")
  @SuppressWarnings({ "unchecked", "rawtypes" })
  void aMapperMakingTheWrongClass() {
    final Mapper<Square, CircleView> square = (Mapper) SQUARE;
    final Mapper<Shape, Framed> framed = map(Shape.class).to(Framed.class).set(Framed::view).from(CIRCLE, square);
    final var refused = assertThrows(IllegalStateException.class, () -> framed.map(new Circle(1)));
    assertTrue(
      refused.getMessage().contains(": it makes a SquareView, and Framed.view is a CircleView"),
      refused::getMessage
    );
  }
}
