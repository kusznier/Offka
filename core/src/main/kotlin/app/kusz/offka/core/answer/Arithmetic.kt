package app.kusz.offka.core.answer

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** The operation of a sum with two numbers. */
enum class SumOperator { TIMES, PLUS, MINUS, DIVIDED_BY, PERCENT_OF }

/** A sum with two numbers. Printing it reveals no numbers. */
data class Sum(val left: BigDecimal, val operator: SumOperator, val right: BigDecimal) {
    override fun toString() = "Sum"
}

sealed interface ArithmeticOutcome {
    data class Value(val value: BigDecimal) : ArithmeticOutcome {
        override fun toString() = "Value"
    }

    data object DivideByZero : ArithmeticOutcome
}

internal val NUMBER_CONTEXT = MathContext(34, RoundingMode.HALF_UP)

fun calculate(sum: Sum): ArithmeticOutcome = when (sum.operator) {
    SumOperator.TIMES -> ArithmeticOutcome.Value(sum.left.multiply(sum.right))
    SumOperator.PLUS -> ArithmeticOutcome.Value(sum.left.add(sum.right))
    SumOperator.MINUS -> ArithmeticOutcome.Value(sum.left.subtract(sum.right))
    SumOperator.PERCENT_OF -> ArithmeticOutcome.Value(sum.left.multiply(sum.right).divide(BigDecimal(100)))
    SumOperator.DIVIDED_BY -> if (sum.right.compareTo(BigDecimal.ZERO) == 0) {
        ArithmeticOutcome.DivideByZero
    } else {
        ArithmeticOutcome.Value(sum.left.divide(sum.right, NUMBER_CONTEXT))
    }
}
