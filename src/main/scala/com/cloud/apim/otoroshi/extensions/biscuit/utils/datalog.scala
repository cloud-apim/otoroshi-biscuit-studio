package com.cloud.apim.otoroshi.extensions.biscuit.utils

import org.biscuitsec.biscuit.token.Policy
import org.biscuitsec.biscuit.token.builder.parser.Parser
import org.biscuitsec.biscuit.token.builder.{Check, Fact, Rule, Term, Utils}

import scala.jdk.CollectionConverters.*
import scala.util.Try
import scala.util.matching.Regex

// reads the lines of datalog written in the entities. a line that cannot be read is an error, it is never left out
object BiscuitDatalog {

  private val expression: Regex = "\\$\\{([^}]*)\\}".r

  // the only values an expression can give outside of a string: an integer, a boolean, a date or some bytes
  private val literals: Seq[Regex] = Seq(
    "-?[0-9]{1,18}".r,
    "true|false".r,
    "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}(:[0-9]{2}(\\.[0-9]{1,9})?)?(Z|[+-][0-9]{2}:[0-9]{2})".r,
    "hex:([0-9a-fA-F]{2})+".r,
  )

  private def clean(line: String): String = line.trim.stripSuffix(";").trim

  // empty lines and lines of comments hold nothing to read
  private def isBlank(line: String): Boolean = line.linesIterator.map(_.trim).forall(l => l.isEmpty || l.startsWith("//"))

  private def read[T](kind: String, lines: Seq[String])(parse: String => Option[T]): Either[String, Seq[T]] = {
    lines.map(clean).filterNot(isBlank).foldLeft[Either[String, Vector[T]]](Right(Vector.empty)) {
      case (Left(err), _) => Left(err)
      // the parser throws on some of the lines that it cannot read
      case (Right(items), line) => Try(parse(line)).toOption.flatten match {
        case None => Left(s"unable to read the $kind '$line'")
        case Some(item) => Right(items :+ item)
      }
    }
  }

  def checks(lines: Seq[String]): Either[String, Seq[Check]] = read("check", lines)(l => Option(Parser.check(l).getOrNull()).map(_._2))

  def facts(lines: Seq[String]): Either[String, Seq[Fact]] = read("fact", lines)(l => Option(Parser.fact(l).getOrNull()).map(_._2))

  def rules(lines: Seq[String]): Either[String, Seq[Rule]] = read("rule", lines)(l => Option(Parser.rule(l).getOrNull()).map(_._2))

  def policies(lines: Seq[String]): Either[String, Seq[Policy]] = read("policy", lines)(l => Option(Parser.policy(l).getOrNull()).map(_._2))

  // the resources are written without any datalog around them, the library makes the facts
  def resources(values: Seq[String]): Seq[Fact] = values.map(clean).filterNot(_.isEmpty).map(v => stringFact("resource", v))

  def stringFact(name: String, values: String*): Fact = Utils.fact(name, values.map(Utils.string).asJava)

  def stringSet(values: Seq[String]): Term = Utils.set(new java.util.HashSet[Term](values.map(Utils.string).asJava))

  // the checks made when an entity is written. a line with an expression can only be read once the expression is replaced
  def validate(checks: Seq[String] = Seq.empty, facts: Seq[String] = Seq.empty, rules: Seq[String] = Seq.empty, policies: Seq[String] = Seq.empty): Either[String, Unit] = {
    def readable(lines: Seq[String]): Seq[String] = lines.filterNot(_.contains("${"))
    for {
      _ <- this.checks(readable(checks))
      _ <- this.facts(readable(facts))
      _ <- this.rules(readable(rules))
      _ <- this.policies(readable(policies))
    } yield ()
  }

  // a name of fact that is put in a rule
  def isName(value: String): Boolean = value.nonEmpty && value.forall(c => Character.isLetterOrDigit(c) || c == '_' || c == ':')

  // a value written between the quotes of a string. the parser has no way to write a quote that gives back the same
  // value, and reads a backslash before the closing quote as a quote of the string
  def isStringContent(value: String): Boolean = !value.exists(c => c == '"' || c == '\\')

  def quoted(value: String): String = {
    if (isStringContent(value)) s""""$value""""
    else throw new IllegalArgumentException(s"the value '$value' cannot be written in datalog")
  }

  // replaces the expressions of a line, one by one: what an expression gives is a value of the line and never datalog
  def evaluateLine(line: String)(evaluate: String => String): Either[String, String] = {
    val result = new StringBuilder()

    // whether the end of the text is in a string, with the same reading of the strings as the parser
    def endsInString(text: CharSequence): Boolean = {
      var inString = false
      var i = 0
      while (i < text.length) {
        val c = text.charAt(i)
        if (inString && c == '\\' && i + 1 < text.length && text.charAt(i + 1) == '"') i += 1
        else if (c == '"') inString = !inString
        i += 1
      }
      inString
    }

    val error = expression.findAllMatchIn(line).foldLeft((0, Option.empty[String])) {
      case ((position, Some(err)), _) => (position, Some(err))
      case ((position, None), found) =>
        result.append(line.substring(position, found.start))
        val value = evaluate(found.matched)
        val allowed =
          if (endsInString(result)) isStringContent(value) && !result.lastOption.contains('\\')
          else literals.exists(_.matches(value))
        result.append(value)
        (found.end, if (allowed) None else Some(s"the value of '${found.matched}' cannot be used in '$line'"))
    }
    error match {
      case (_, Some(err)) => Left(err)
      case (position, None) => Right(result.append(line.substring(position)).toString)
    }
  }

  def evaluateLines(lines: Seq[String])(evaluate: String => String): Either[String, Seq[String]] = {
    lines.foldLeft[Either[String, Vector[String]]](Right(Vector.empty)) {
      case (Left(err), _) => Left(err)
      case (Right(items), line) if !line.contains("${") => Right(items :+ line)
      case (Right(items), line) => evaluateLine(line)(evaluate).map(items :+ _)
    }
  }
}
