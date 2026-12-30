package com.cloud.apim.otoroshi.extensions.biscuit.entities

import com.cloud.apim.otoroshi.extensions.biscuit.utils.{BiscuitDatalog, BiscuitUtils}
import com.cloud.apim.otoroshi.extensions.biscuit.utils.BiscuitUtils.handleBiscuitErrors
import org.biscuitsec.biscuit.crypto.KeyPair
import org.biscuitsec.biscuit.token.Biscuit
import org.biscuitsec.biscuit.token.builder.{Block, Fact}
import org.biscuitsec.biscuit.token.builder.Utils.{fact, string}
import org.joda.time.DateTime
import otoroshi.api.{GenericResourceAccessApiWithStateAndWriteValidation, Resource, ResourceVersion}
import otoroshi.env.Env
import otoroshi.models.*
import otoroshi.next.extensions.AdminExtensionId
import otoroshi.security.IdGenerator
import otoroshi.storage.*
import otoroshi.utils.syntax.implicits.*
import otoroshi_plugins.com.cloud.apim.otoroshi.extensions.biscuit.{BiscuitExtensionDatastores, BiscuitExtensionState, biscuitExtension}
import play.api.libs.json.*

import java.security.SecureRandom
import scala.concurrent.duration.{DurationLong, FiniteDuration}
import scala.concurrent.{ExecutionContext, Future}
import scala.jdk.CollectionConverters.*
import scala.util.{Failure, Success, Try}

case class BiscuitForgeConfig(
  checks: Seq[String] = Seq.empty,
  facts: Seq[String] = Seq.empty,
  resources: Seq[String] = Seq.empty,
  rules: Seq[String] = Seq.empty,
  enableTtl: Boolean = false,
  ttl: FiniteDuration = 1.hour
) {
  def json: JsValue = BiscuitForgeConfig.format.writes(this)

  def createToken(privKeyValue: String, userOpt: Option[PrivateAppsUser] = None, extraFacts: Seq[Fact] = Seq.empty): Either[String, Biscuit] = {

    val keypair = new KeyPair(privKeyValue)
    val rng = new SecureRandom()
    val authority_builder = new Block()

    val config = if (enableTtl)
      copy(
        checks = checks :+
          s"check if time($$time), $$time <= ${DateTime.now().plusMillis(ttl.toMillis.toInt)}"
      )
    else this

    if (userOpt.isDefined) {
      val user = userOpt.get

      authority_builder.add_fact(fact("user_name", Seq(string(user.name)).asJava))
      authority_builder.add_fact(fact("user_email", Seq(string(user.email)).asJava))
      authority_builder.add_fact(fact("user_created_at", Seq(string(user.createdAt.toString)).asJava))
      authority_builder.add_fact(fact("user_id", Seq(string(user.email)).asJava))

      authority_builder.add_fact(fact("auth_method", Seq(string("user")).asJava))

      user.tags.foreach { tag =>
        authority_builder.add_fact(fact("user_tag", Seq(string(tag)).asJava))
      }

      user.metadata.foreach {
        case (key, value) => authority_builder.add_fact(fact("user_metadata", Seq(string(key), string(value)).asJava))
      }
    }

    extraFacts.foreach(r => authority_builder.add_fact(r))

    for {
      checkList <- BiscuitDatalog.checks(config.checks)
      factList <- BiscuitDatalog.facts(config.facts)
      ruleList <- BiscuitDatalog.rules(config.rules)
      token <- {
        BiscuitDatalog.resources(config.resources).foreach(r => authority_builder.add_fact(r))
        checkList.foreach(r => authority_builder.add_check(r))
        factList.foreach(r => authority_builder.add_fact(r))
        ruleList.foreach(r => authority_builder.add_rule(r))
        Try(Biscuit.make(rng, keypair, authority_builder.build())).toEither match {
          case Left(err: org.biscuitsec.biscuit.error.Error) =>
            Left(handleBiscuitErrors(err))
          case Left(_) =>
            Left(handleBiscuitErrors(new org.biscuitsec.biscuit.error.Error.InternalError()))
          case Right(biscuitToken) => Right(biscuitToken)
        }
      }
    } yield token
  }

  // the expressions of the lines of datalog only give values, see BiscuitDatalog.evaluateLine
  def evaluateEl(evaluate: String => String): Either[String, BiscuitForgeConfig] = {
    for {
      checkLines <- BiscuitDatalog.evaluateLines(checks)(evaluate)
      factLines <- BiscuitDatalog.evaluateLines(facts)(evaluate)
      ruleLines <- BiscuitDatalog.evaluateLines(rules)(evaluate)
    } yield copy(checks = checkLines, facts = factLines, rules = ruleLines, resources = resources.map(evaluate))
  }
}

object BiscuitForgeConfig {
  val format = new Format[BiscuitForgeConfig] {
    override def writes(o: BiscuitForgeConfig): JsValue = {
      Json.obj(
        "checks" -> o.checks,
        "facts" -> o.facts,
        "resources" -> o.resources,
        "rules" -> o.rules,
        "enable_ttl" -> o.enableTtl,
        "ttl" -> o.ttl.toMillis,
      )
    }

    override def reads(json: JsValue): JsResult[BiscuitForgeConfig] =
      Try {
        BiscuitForgeConfig(
          checks = (json \ "checks").asOpt[Seq[String]].getOrElse(Seq.empty),
          facts = (json \ "facts").asOpt[Seq[String]].getOrElse(Seq.empty),
          resources = (json \ "resources").asOpt[Seq[String]].getOrElse(Seq.empty),
          rules = (json \ "rules").asOpt[Seq[String]].getOrElse(Seq.empty),
          enableTtl = (json \ "enable_ttl").asOpt[Boolean].getOrElse(false),
          ttl = (json \ "ttl").asOpt[Long].map(_.millis).getOrElse(1.hour),
        )
      } match {
        case Failure(e) => JsError(e.getMessage)
        case Success(e) => JsSuccess(e)
      }
  }
}

case class BiscuitTokenForge(
  id: String,
  name: String = "",
  description: String = "",
  keypairRef: String,
  config: BiscuitForgeConfig,
  tags: Seq[String] = Seq.empty,
  metadata: Map[String, String] = Map.empty,
  location: EntityLocation = EntityLocation.default,
  remoteFactsLoaderRef: Option[String] = None
) extends EntityLocationSupport {
  def json: JsValue = BiscuitTokenForge.format.writes(this)

  def internalId: String = id

  def theDescription: String = description

  def theMetadata: Map[String, String] = metadata

  def theName: String = name

  def theTags: Seq[String] = tags

  // an entity is usable from its own tenant, or from every tenant when it is located in all of them
  private def usable(entity: EntityLocationSupport): Boolean = BiscuitUtils.isUsableFrom(entity, location)

  def forgeToken(remoteFactsCtx: JsValue = JsNull, userOpt: Option[PrivateAppsUser] = None, extraFacts: Seq[Fact] = Seq.empty)(using env: Env, ec: ExecutionContext): Future[Either[String, Biscuit]] = {
    env.biscuitExtension.states.keypair(keypairRef) match {
      case None => Left("keypair entity not found").vfuture
      case Some(kp) if !usable(kp) => {
        env.biscuitExtension.logger.error(s"the keypair '${kp.id}' is not in the tenant of the forge '${id}'")
        Left("keypair entity not found in the tenant of the forge").vfuture
      }
      case Some(kp) if kp.pubKey.isEmpty || kp.privKey.isEmpty => Left("public or private key not defined in keypair entity").vfuture
      case Some(kp) => {
        remoteFactsLoaderRef match {
          case None => config.createToken(kp.privKey, userOpt, extraFacts).left.map(err => s"unable to forge token : ${err}").vfuture
          case Some(remoteFactsRef) => {
            env.biscuitExtension.states.biscuitRemoteFactsLoader(remoteFactsRef) match {
              case None => Left("remote facts entity not found").vfuture
              case Some(loader) if !usable(loader) => {
                env.biscuitExtension.logger.error(s"the remote facts loader '${loader.id}' is not in the tenant of the forge '${id}'")
                Left("remote facts entity not found in the tenant of the forge").vfuture
              }
              case Some(loader) => {
                loader.loadFacts(remoteFactsCtx).map {
                  case Left(error) => Left(error)
                  case Right(remoteFacts) => {
                    val finalConfig = config.copy(
                      facts = config.facts ++ remoteFacts.facts ++ remoteFacts.acl ++ remoteFacts.roles,
                    )
                    finalConfig.createToken(kp.privKey, userOpt, extraFacts).left.map(err => s"unable to forge token : ${err}")
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  def createToken(privKeyValue: String, userOpt: Option[PrivateAppsUser] = None): Either[String, Biscuit] = {
    config.createToken(privKeyValue, userOpt)
  }
}

object BiscuitTokenForge {
  val format = new Format[BiscuitTokenForge] {
    override def writes(o: BiscuitTokenForge): JsValue = {
      o.location.jsonWithKey ++ Json.obj(
        "id" -> o.id,
        "name" -> o.name,
        "description" -> o.description,
        "metadata" -> o.metadata,
        "keypair_ref" -> o.keypairRef,
        "config" -> o.config.json,
        "tags" -> JsArray(o.tags.map(JsString.apply)),
        "remote_facts_ref" -> o.remoteFactsLoaderRef
      )
    }

    override def reads(json: JsValue): JsResult[BiscuitTokenForge] =
      Try {
        BiscuitTokenForge(
          location = EntityLocation.readFromKey(json),
          id = (json \ "id").as[String],
          name = (json \ "name").as[String],
          description = (json \ "description").asOpt[String].getOrElse("--"),
          keypairRef = (json \ "keypair_ref").asOpt[String].getOrElse("--"),
          metadata = (json \ "metadata").asOpt[Map[String, String]].getOrElse(Map.empty),
          tags = (json \ "tags").asOpt[Seq[String]].getOrElse(Seq.empty[String]),
          config = json.select("config").asOpt(using BiscuitForgeConfig.format).getOrElse(BiscuitForgeConfig()),
          remoteFactsLoaderRef = json.select("remote_facts_ref").asOpt[String]
        )
      } match {
        case Failure(e) => JsError(e.getMessage)
        case Success(e) => JsSuccess(e)
      }
  }

  def resource(env: Env, datastores: BiscuitExtensionDatastores, states: BiscuitExtensionState): Resource = {
    Resource(
      "BiscuitForge",
      "biscuit-forges",
      "biscuit-forge",
      "biscuit.extensions.cloud-apim.com",
      ResourceVersion("v1", true, false, true),
      new BiscuitTokenForgeResourceAccess(env, datastores, states)
    )
  }
}

object BiscuitTokenForgeResourceAccess {
  private def validated(entity: BiscuitTokenForge): Either[JsValue, BiscuitTokenForge] = {
    BiscuitDatalog.validate(entity.config.checks, entity.config.facts, entity.config.rules) match {
      case Left(err) => Left(BiscuitUtils.badEntity(err))
      case Right(_) => Right(entity)
    }
  }
}

class BiscuitTokenForgeResourceAccess(env: Env, datastores: BiscuitExtensionDatastores, states: BiscuitExtensionState)
  extends GenericResourceAccessApiWithStateAndWriteValidation[BiscuitTokenForge](
    format = BiscuitTokenForge.format,
    clazz = classOf[BiscuitTokenForge],
    keyf = id => datastores.biscuitTokenForgeDataStore.key(id),
    extractIdf = c => datastores.biscuitTokenForgeDataStore.extractId(c),
    extractIdJsonf = json => json.select("id").asString,
    idFieldNamef = () => "id",
    tmpl = (_, _, _) => {
      BiscuitTokenForge(
        id = IdGenerator.namedId("biscuit-forge", env),
        name = "New biscuit forge",
        description = "New biscuit forge",
        location = EntityLocation.default,
        config = BiscuitForgeConfig(),
        keypairRef = ""
      ).json
    },
    canRead = true,
    canCreate = true,
    canUpdate = true,
    canDelete = true,
    canBulk = true,
    stateAll = () => states.allBiscuitTokenForge(),
    stateOne = id => states.biscuitTokenForge(id),
    stateUpdate = values => states.updateBiscuitTokenForge(values),
    writeValidator = (entity, _, _, _, _, _, _) => BiscuitTokenForgeResourceAccess.validated(entity).vfuture,
    writeChecker = (entity, _, _, _, _, _, _) => BiscuitTokenForgeResourceAccess.validated(entity).vfuture,
  ) {

  // a forge gives the use of the entities that it names: who writes it has to be able to read them. this is only called
  // for the callers with limited rights
  override def grantsMoreThan(json: JsValue, user: BackOfficeUser)(using env: Env): Boolean = {
    def unreadable(entity: Option[EntityLocationSupport]): Boolean = entity.exists(e => !BiscuitUtils.canRead(user, e))
    // what an expression will name is not known yet
    def expression(ref: String, tenant: TenantId): Boolean = ref.contains("${") && !user.rights.tenantAdmin(tenant)
    BiscuitTokenForge.format.reads(json) match {
      case JsSuccess(forge, _) =>
        val refs = Seq(forge.keypairRef) ++ forge.remoteFactsLoaderRef
        unreadable(states.keypair(forge.keypairRef)) ||
          unreadable(forge.remoteFactsLoaderRef.flatMap(states.biscuitRemoteFactsLoader)) ||
          refs.exists(ref => expression(ref, forge.location.tenant))
      case _ => false
    }
  }
}

trait BiscuitTokenForgeDataStore extends BasicStore[BiscuitTokenForge]

class KvBiscuitTokenForgeDataStore(extensionId: AdminExtensionId, redisCli: RedisLike, _env: Env)
  extends BiscuitTokenForgeDataStore
    with RedisLikeStore[BiscuitTokenForge] {
  override def fmt: Format[BiscuitTokenForge] = BiscuitTokenForge.format

  override def redisLike(using env: Env): RedisLike = redisCli

  override def key(id: String): String = s"${_env.storageRoot}:extensions:${extensionId.cleanup}:biscuit:forge:$id"

  override def extractId(value: BiscuitTokenForge): String = value.id
}