package otoroshi_plugins.com.cloud.apim.otoroshi.extensions.biscuit.plugins

import org.apache.pekko.Done
import com.cloud.apim.otoroshi.extensions.biscuit.entities.{BiscuitExtractorConfig, VerificationContext, VerifierConfig}
import com.cloud.apim.otoroshi.extensions.biscuit.utils.{BiscuitDatalog, BiscuitUtils}
import org.biscuitsec.biscuit.datalog.{Origin, SymbolTable}
import org.biscuitsec.biscuit.token.builder.Fact
import org.biscuitsec.biscuit.token.builder.Term.Str
import org.biscuitsec.biscuit.token.{Biscuit, UnverifiedBiscuit}
import org.joda.time.DateTime
import otoroshi.env.Env
import otoroshi.models.PrivateAppsUser
import otoroshi.next.plugins.api.*
import otoroshi.security.IdGenerator
import otoroshi.utils.syntax.implicits.*
import otoroshi_plugins.com.cloud.apim.otoroshi.extensions.biscuit.{biscuitExtension, biscuitExtensionOpt}
import play.api.Logger
import play.api.libs.json.*
import play.api.mvc.Results

import scala.concurrent.{ExecutionContext, Future}
import scala.jdk.CollectionConverters.*
import scala.util.{Failure, Success, Try}

case class BiscuitUserExtractorConfig(
  keypairRef: String = "",
  pubKey: Option[String] = None,
  pubKeyAlg: Option[String] = None,
  enforce: Boolean = true,
  extractorType: String = "header",
  extractorName: String = "Authorization",
  userIdKey: String = "user_id",
  nameKey: String = "name",
  emailKey: String = "email",
  validations: JsObject = Json.obj(),
  verifierRef: Option[String] = None,
) extends NgPluginConfig {
  def json: JsValue = BiscuitUserExtractorConfig.format.writes(this)
}

object BiscuitUserExtractorConfig {
  val configFlow: Seq[String] = Seq("keypair_ref", "pub_key", "pub_key_alg", "enforce", "extractor_type", "extractor_name", "email_key", "name_key", "user_id_key", "verifier_ref", "validations")
  val format = new Format[BiscuitUserExtractorConfig] {
    override def writes(o: BiscuitUserExtractorConfig): JsValue = Json.obj(
      "keypair_ref" -> o.keypairRef,
      "pub_key" -> o.pubKey,
      "pub_key_alg" -> o.pubKeyAlg,
      "enforce" -> o.enforce,
      "extractor_type" -> o.extractorType,
      "extractor_name" -> o.extractorName,
      "email_key" -> o.emailKey,
      "name_key" -> o.nameKey,
      "user_id_key" -> o.userIdKey,
      "validations" -> o.validations,
      "verifier_ref" -> o.verifierRef,
    )

    override def reads(json: JsValue): JsResult[BiscuitUserExtractorConfig] = Try {
      BiscuitUserExtractorConfig(
        keypairRef = json.select("keypair_ref").asOpt[String].getOrElse(""),
        pubKey = json.select("pub_key").asOpt[String],
        pubKeyAlg = json.select("pub_key_alg").asOpt[String],
        enforce = json.select("enforce").asOpt[Boolean].getOrElse(true),
        extractorType = json.select("extractor_type").asOpt[String].getOrElse(""),
        extractorName = json.select("extractor_name").asOpt[String].getOrElse(""),
        emailKey = json.select("email_key").asOpt[String].orElse(json.select("username_key").asOpt[String]).getOrElse("email"),
        nameKey = json.select("name_key").asOpt[String].getOrElse("name"),
        userIdKey = json.select("user_id_key").asOpt[String].getOrElse("user"),
        validations = json.select("validations").asOpt[JsObject]
          .orElse(json.select("validations").asOpt[String].flatMap(s => Try(Json.parse(s).asObject).toOption))
          .getOrElse(Json.obj()),
        verifierRef = json.select("verifier_ref").asOpt[String],
      )
    } match {
      case Failure(exception) => JsError(exception.getMessage)
      case Success(value) => JsSuccess(value)
    }
  }

  def configSchema: Option[JsObject] = Some(Json.obj(
    "keypair_ref" -> Json.obj(
      "type" -> "select",
      "label" -> s"Biscuit Keypair Reference",
      "props" -> Json.obj(
        "isClearable" -> true,
        "optionsFrom" -> s"/bo/api/proxy/apis/biscuit.extensions.cloud-apim.com/v1/biscuit-keypairs",
        "optionsTransformer" -> Json.obj(
          "label" -> "name",
          "value" -> "id",
        ),
      ),
    ),
    "enforce" -> Json.obj(
      "type" -> "bool",
      "label" -> "Enforce"
    ),
    "extractor_type" -> Json.obj(
      "type" -> "select",
      "label" -> s"Extractor type",
      "props" -> Json.obj(
        "options" -> Seq(
          Json.obj("label" -> "Header", "value" -> "header"),
          Json.obj("label" -> "Cookies", "value" -> "cookie"),
          Json.obj("label" -> "Query params", "value" -> "query")
        )
      ),
    ),
    "extractor_name" -> Json.obj(
      "type" -> "string",
      "label" -> "Biscuit field name"
    ),
    "email_key" -> Json.obj(
      "type" -> "string",
      "label" -> "User email biscuit key"
    ),
    "pub_key" -> Json.obj(
      "type" -> "string",
      "label" -> "Biscuit public key"
    ),
    "pub_key_alg" -> Json.obj(
      "type" -> "string",
      "label" -> "Biscuit public alg.",
      "placeholder" -> "default: ED25519"
    ),
    "name_key" -> Json.obj(
      "type" -> "string",
      "label" -> "User name biscuit key"
    ),
    "user_id_key" -> Json.obj(
      "type" -> "string",
      "label" -> "User ID biscuit key"
    ),
    "validations" -> Json.obj(
      "type" -> "monaco-json",
      "label" -> "Additional biscuit validations",
      "props" -> Json.obj(
        "editorOnly" -> false,
      )
    ),
    "verifier_ref" -> Json.obj(
      "type" -> "select",
      "label" -> s"Biscuit Verifier",
      "placeholder" -> "Optional biscuit verifier",
      "props" -> Json.obj(
        "placeholder" -> "Optional biscuit verifier",
        "isClearable" -> true,
        "optionsFrom" -> s"/bo/api/proxy/apis/biscuit.extensions.cloud-apim.com/v1/biscuit-verifiers",
        "optionsTransformer" -> Json.obj(
          "label" -> "name",
          "value" -> "id",
        ),
      ),
    )
  ))
}

class BiscuitUserExtractor extends NgPreRouting {

  private val logger = Logger("biscuit-user-extractor-plugin")

  override def name: String = "Cloud APIM - Biscuit User Extractor"

  override def description: Option[String] = "This plugin extract an user from a biscuit token".some

  override def defaultConfigObject: Option[NgPluginConfig] = Some(BiscuitUserExtractorConfig())

  override def core: Boolean = false

  override def noJsForm: Boolean = true

  override def configFlow: Seq[String] = BiscuitUserExtractorConfig.configFlow

  override def configSchema: Option[JsObject] = BiscuitUserExtractorConfig.configSchema

  override def visibility: NgPluginVisibility = NgPluginVisibility.NgUserLand

  override def categories: Seq[NgPluginCategory] = Seq(NgPluginCategory.Custom("Cloud APIM"), NgPluginCategory.Custom("Biscuit Studio"), NgPluginCategory.AccessControl)

  override def steps: Seq[NgStep] = Seq(NgStep.PreRoute)

  override def start(env: Env): Future[Unit] = {
    env.biscuitExtensionOpt.foreach { ext =>
      ext.logger.info("the 'Cloud APIM - Biscuit User Extractor' plugin is available !")
    }
    ().vfuture
  }

  override def preRoute(
    ctx: NgPreRoutingContext
  )(using env: Env, ec: ExecutionContext): Future[Either[NgPreRoutingError, Done]] = {
    val _config = ctx.cachedConfig(internalName)(BiscuitUserExtractorConfig.format).getOrElse(BiscuitUserExtractorConfig())
    // the validations hold lines of datalog, their expressions are evaluated apart
    val config = BiscuitUserExtractorConfig.format
      .reads(_config.copy(validations = Json.obj()).json.evaluateElOnStrings(ctx.attrs))
      .get
      .copy(validations = _config.validations)
    val pubKey: Option[org.biscuitsec.biscuit.crypto.PublicKey] = env.biscuitExtensionOpt.flatMap(_.states.keypair(config.keypairRef)) match {
      case None => config.pubKey.flatMap(pk => Try(new org.biscuitsec.biscuit.crypto.PublicKey(BiscuitUtils.getAlgo(config.pubKeyAlg.getOrElse("ED25519")), pk)).toOption)
      case Some(keypair) => keypair.getPubKey.some
    }
    pubKey match {
      case None => handleError("No public key found for biscuit validation")
      case Some(pubKey) => {
        BiscuitExtractorConfig(config.extractorType, config.extractorName).extractToken(ctx.request, None, ctx.attrs) match {
          case Some(token) => {
            Try(Biscuit.from_b64url(token, pubKey)).toEither match {
              case Left(err) => if (config.enforce) handleError(s"Unable to deserialize Biscuit token : ${err}") else Done.right.vfuture
              case Right(biscuitUnverified) => {
                Try(biscuitUnverified.verify(pubKey)).toEither match {
                  case Left(err) => if (config.enforce) handleError(s"Biscuit token is not valid : ${err}") else Done.right.vfuture
                  case Right(biscuitToken) => verifyToken(ctx, token, biscuitToken, config).flatMap {
                    case Left(err) => {
                      logger.error(s"invalid biscuit token on route '${ctx.route.id}': ${err}")
                      if (config.enforce) handleError("invalid biscuit token") else Done.right.vfuture
                    }
                    case Right(_) => extractIdNameAndEmail(ctx, biscuitToken, config)
                  }
                }
              }
            }
          }
          case None => if (config.enforce) unauthorized(Json.obj("error" -> "unauthorized", "error_description" -> "Biscuit not found in request")) else Done.right.vfuture
        }
      }
    }
  }

  // the token the user comes from is the one that is verified, with its own checks and its revocation
  private def verifyToken(ctx: NgPreRoutingContext, token: String, biscuitToken: Biscuit, config: BiscuitUserExtractorConfig)(using env: Env, ec: ExecutionContext): Future[Either[String, Unit]] = {
    val context = VerificationContext(ctx.route, ctx.request, None, None, ctx.attrs).some
    config.verifierRef.filter(_.trim.nonEmpty) match {
      case Some(ref) => env.biscuitExtension.states.biscuitVerifier(ref) match {
        case None => Left(s"verifier '${ref}' not found").vfuture
        case Some(verifier) => verifier.config.evaluateEl(ctx.attrs) match {
          case Left(err) => Left(err).vfuture
          case Right(verifierConfig) => verifier.copy(config = verifierConfig).verifyBase64Token(token, context)
        }
      }
      case None => {
        def lines(name: String): Seq[String] = config.validations.select(name).asOpt[Seq[String]].getOrElse(Seq.empty[String])
        VerifierConfig(checks = lines("checks"), facts = lines("facts"), rules = lines("rules"), policies = lines("policies")).evaluateEl(ctx.attrs) match {
          case Left(err) => Left(err).vfuture
          case Right(validations) => validations.verify(biscuitToken, context)
        }
      }
    }
  }

  def extractBiscuitTokenInfo(biscuitToken: Biscuit): JsObject = {
    var finalProfile = Json.obj()

    val clazz = classOf[UnverifiedBiscuit]
    Try(clazz.getField("symbols"))
      .orElse(Try(clazz.getDeclaredField("symbols")))
      .toOption
      .map { f =>
        f.setAccessible(true)
        f
      }.flatMap(v => Option(v.get(biscuitToken))).map(_.asInstanceOf[SymbolTable]).foreach { symbols =>
        // only the facts of the first block, the one signed by the keypair: any holder of the token can add the others
        Option(biscuitToken.authorizer().facts().facts().get(new Origin(0))).toSeq.flatMap(_.asScala).foreach { fact =>
          val nameLng = fact.predicate().name().toInt
          val name = symbols.get_s(nameLng)
          val value: String = fact.predicate().terms().asScala.map(t => symbols.print_term(t)).mkString(", ")
          if (name.isDefined) {
            val cleanValue = value.replaceAll("^\"|\"$", "").replace("\\\"", "\"")
            val cleanName = name.get()
            finalProfile.value.get(cleanName) match {
              case None => finalProfile = finalProfile + (name.get() -> JsString(cleanValue))
              case Some(JsString(str)) => finalProfile = finalProfile + (name.get() -> Json.arr(str, JsString(cleanValue)))
              case Some(JsArray(arr)) => finalProfile = finalProfile + (name.get() -> JsArray(arr :+ JsString(cleanValue)))
              case Some(jsv) => finalProfile = finalProfile + (name.get() -> Json.arr(jsv, JsString(cleanValue)))
            }
          }
        }
      }
    finalProfile
  }

  def extractIdNameAndEmail(ctx: NgPreRoutingContext, biscuitToken: Biscuit, config: BiscuitUserExtractorConfig): Future[Either[NgPreRoutingError, Done]] = {
    def query(name: String, key: String) = {
      // the keys can come from an expression
      if (BiscuitDatalog.isName(key)) biscuitToken.authorizer().query(s"${name}($$id) <- ${key}($$id)")
      else java.util.Collections.emptySet[Fact]()
    }
    val otoroshiEmail = query("biscuit_email", config.emailKey)
    val otoroshiName = query("biscuit_name", config.nameKey)
    val otoroshiUserId = query("biscuit_user_id", config.userIdKey)

    val biscuitUserId: Option[String] = {
      Try(otoroshiUserId).toOption
        .map(_.asScala)
        .flatMap(_.headOption)
        .filter(_.name() == "biscuit_user_id")
        .map(_.terms().asScala)
        .flatMap(_.headOption)
        .flatMap {
          case str: Str => str.getValue.some
          case _ => None
        }
    }

    val biscuitEmail: Option[String] = {
      Try(otoroshiEmail).toOption
        .map(_.asScala)
        .flatMap(_.headOption)
        .filter(_.name() == "biscuit_email")
        .map(_.terms().asScala)
        .flatMap(_.headOption)
        .flatMap {
          case str: Str => str.getValue.some
          case _ => None
        }
    }

    val biscuitName: Option[String] = {
      Try(otoroshiName).toOption
        .map(_.asScala)
        .flatMap(_.headOption)
        .filter(_.name() == "biscuit_name")
        .map(_.terms().asScala)
        .flatMap(_.headOption)
        .flatMap {
          case str: Str => str.getValue.some
          case _ => None
        }
      }

    val finalProfile = extractBiscuitTokenInfo(biscuitToken)
    (biscuitUserId, biscuitEmail, biscuitName) match {
      case (userId, Some(userEmail), userName) => {
        val user: PrivateAppsUser = PrivateAppsUser(
          randomId = userId.getOrElse(IdGenerator.uuid),
          name = userName.getOrElse(userEmail),
          email = userEmail,
          otoroshiData = None,
          profile = finalProfile,
          token = Json.obj("biscuit" -> biscuitToken.serialize_b64url()),
          realm = s"BiscuitUserExtractor@${ctx.route.serviceDescriptor.id}",
          authConfigId = s"BiscuitUserExtractor@${ctx.route.serviceDescriptor.id}",
          createdAt = DateTime.now(),
          expiredAt = DateTime.now().plusHours(1),
          lastRefresh = DateTime.now(),
          tags = Seq.empty,
          metadata = Map.empty,
          location = ctx.route.serviceDescriptor.location
        )
        ctx.attrs.put(otoroshi.plugins.Keys.UserKey -> user)
        Done.right.vfuture
      }
      case _ => if (config.enforce) unauthorized(Json.obj("error" -> "unauthorized", "error_description" -> "Bad user extraction, user id or username not valid")) else Done.right.vfuture
    }
  }

  def unauthorized(error: JsObject): Future[Either[NgPreRoutingError, Done]] = {
    NgPreRoutingErrorWithResult(Results.Unauthorized(error)).leftf
  }

  def handleError(message: String): Future[Either[NgPreRoutingError, Done]] = {
    NgPreRoutingErrorWithResult(Results.Unauthorized(Json.obj("error" -> message))).leftf
  }
}