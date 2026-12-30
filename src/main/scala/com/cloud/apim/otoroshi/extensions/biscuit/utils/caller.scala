package com.cloud.apim.otoroshi.extensions.biscuit.utils

import otoroshi.actions.{ApiActionContext, BackOfficeActionContextAuth}
import otoroshi.env.Env
import otoroshi.models.RightsChecker.WriterOf
import otoroshi.models.{ApiKey, BackOfficeUser, EntityKind, EntityLocationSupport, TenantId}
import play.api.mvc.RequestHeader

// who calls a route of the extension: otoroshi only checks that they are authenticated, their rights are checked here
trait BiscuitCaller {
  def canRead(entity: EntityLocationSupport): Boolean
  // whether they can write this kind of entities somewhere in the current tenant
  def canWriteKind(clazz: Class[?]): Boolean
  def isSuperAdmin: Boolean
}

object BiscuitCaller {

  private def canWriteKind(user: BackOfficeUser, tenant: TenantId, clazz: Class[?])(using env: Env): Boolean = {
    WriterOf(EntityKind.ofClass(clazz)).canPerform(user, tenant)
  }

  def adminApi(request: RequestHeader, apikey: ApiKey)(using env: Env): BiscuitCaller = new BiscuitCaller {
    private val ctx = ApiActionContext(apikey, request.withBody(()))
    override def canRead(entity: EntityLocationSupport): Boolean = ctx.canUserRead(entity)
    override def isSuperAdmin: Boolean = ctx.userIsSuperAdmin
    override def canWriteKind(clazz: Class[?]): Boolean = ctx.backOfficeUser match {
      case Left(_) => false
      case Right(None) => true
      case Right(Some(user)) => BiscuitCaller.canWriteKind(user, ctx.currentTenant, clazz)
    }
  }

  def backoffice(request: RequestHeader, user: Option[BackOfficeUser])(using env: Env): BiscuitCaller = new BiscuitCaller {
    private val ctx = user.map(u => BackOfficeActionContextAuth(request.withBody(()), u))
    override def canRead(entity: EntityLocationSupport): Boolean = ctx.exists(_.canUserRead(entity))
    override def isSuperAdmin: Boolean = ctx.exists(_.user.rights.superAdmin)
    override def canWriteKind(clazz: Class[?]): Boolean = ctx.exists(c => BiscuitCaller.canWriteKind(c.user, c.currentTenant, clazz))
  }
}
