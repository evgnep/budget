package su.nepom.budget.db.android.dao

import su.nepom.budget.db.android.AndroidSession
import su.nepom.budget.db.android.mapping.tagsFromDb
import su.nepom.budget.db.android.mapping.toContent
import su.nepom.budget.db.android.mapping.toRow
import su.nepom.budget.db.dao.AccountDao
import su.nepom.budget.db.dao.AccountDao.CurrencyExchangeAccount
import su.nepom.budget.event.AccountContent
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.InterestRole
import su.nepom.budget.model.Uuid
import su.nepom.budget.model.uuidCode

internal class AndroidAccountDao(session: AndroidSession) :
  AbstractAndroidCrudDao<AccountContent>(session), AccountDao {

  private val dao get() = session.room.accounts()

  override fun readAll(): List<AccountContent> = dao.getAll().map { it.toContent() }

  override fun readById(id: Uuid): AccountContent? = dao.getById(id.id)?.toContent()

  override fun readCount(): Int = dao.count()

  override fun write(entity: AccountContent) = dao.upsert(entity.toRow())

  override fun getAllTags(): Set<String> = session.doReadOp {
    dao.allTags().flatMapTo(sortedSetOf()) { it.tagsFromDb() }
  }

  override fun getCurrencyExchangeAccounts(
    currencyOne: CurrencyId,
    currencyTwo: CurrencyId,
  ): CurrencyExchangeAccount = session.doReadOp {
    val ones =
      dao.byCurrencyAndPair(currencyOne.uuidCode(), currencyTwo.uuidCode()).map { it.toContent() }
    val twos =
      dao.byCurrencyAndPair(currencyTwo.uuidCode(), currencyOne.uuidCode()).map { it.toContent() }
    when {
      ones.isEmpty() && twos.isEmpty() -> CurrencyExchangeAccount.NotFound
      ones.size == 1 && twos.size == 1 -> CurrencyExchangeAccount.Success(
        ones.single(),
        twos.single()
      )

      ones.size > 1 || twos.size > 1 -> CurrencyExchangeAccount.Failure.TOO_MANY_PAIRS
      else -> CurrencyExchangeAccount.Failure.NO_PAIR
    }
  }

  override fun validateNew(new: AccountContent) {
    validatePairCurrency(new)
    validateInterestRole(new)
    validateCoverOverspend(new)
  }

  override fun validateUpdate(old: AccountContent, new: AccountContent) {
    require(new.currency.uuid == old.currency.uuid) { "You can't change currency" }
    require(new.kind == old.kind) { "You can't change kind" }
    validatePairCurrency(new)
    validateInterestRole(new)
    validateCoverOverspend(new)
  }

  private fun validateCoverOverspend(content: AccountContent) {
    require(!content.coverOverspend || content.kind == AccountKind.BUDGET) {
      "coverOverspend is only allowed for BUDGET accounts"
    }
    require(content.coveragePriority == 0 || content.kind == AccountKind.BUDGET) {
      "coveragePriority is only allowed for BUDGET accounts"
    }
    require(content.coveragePriority >= 0) { "coveragePriority must not be negative" }
  }

  private fun validateInterestRole(content: AccountContent) {
    require(content.interestRole == InterestRole.NONE || content.kind == AccountKind.BUDGET) {
      "interestRole is only allowed for BUDGET accounts"
    }
  }

  private fun validatePairCurrency(content: AccountContent) {
    val pairCurrency = content.pairCurrency ?: return
    require(content.kind == AccountKind.BUDGET) { "pairCurrency is only allowed for BUDGET accounts" }
    require(pairCurrency.uuid != content.currency.uuid) { "pairCurrency can't be the same as account currency" }
  }
}
