package uk.gov.justice.digital.hmpps.prisonerfinancegeneralledgerapi.jpa.repositories

import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.domain.Specification
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import uk.gov.justice.digital.hmpps.prisonerfinancegeneralledgerapi.jpa.entities.PostingEntity
import uk.gov.justice.digital.hmpps.prisonerfinancegeneralledgerapi.jpa.entities.enums.AccountType
import uk.gov.justice.digital.hmpps.prisonerfinancegeneralledgerapi.jpa.entities.enums.PostingType
import uk.gov.justice.digital.hmpps.prisonerfinancegeneralledgerapi.jpa.specifications.PostingsSpecification
import uk.gov.justice.digital.hmpps.prisonerfinancegeneralledgerapi.models.responses.StatementEntryOppositePostingResponse
import java.time.Instant
import java.util.UUID

@Repository
interface PostingsDataRepository :
  JpaRepository<PostingEntity, UUID>,
  JpaSpecificationExecutor<PostingEntity> {

  fun getPostingsBySubAccountsPrisoner(
    accountId: UUID,
    page: Pageable,
    subAccounts: List<UUID>,
    startDate: Instant? = null,
    endDate: Instant? = null,
    credit: Boolean = false,
    debit: Boolean = false,
    description: String? = null,
  ): Page<PostingEntity> {
    val spec = Specification.allOf(
      PostingsSpecification.bySubAccountIds(subAccounts),
      PostingsSpecification.createdBetween(startDate, endDate),
      PostingsSpecification.byPostingType(credit, debit),
      PostingsSpecification.byDescription(description),
    )
    @EntityGraph(
      attributePaths = [
        "postingBalanceEntity",
        "transactionEntity",
        "subAccountEntity.parentAccountEntity",
      ],
    )
    return findAll(spec, page)
  }
  override fun findAll(spec: Specification<PostingEntity>, pageable: Pageable): Page<PostingEntity>

  @Query(
    """
  SELECT CASE WHEN COUNT(a.id) > 0 THEN true ELSE false END
  FROM AccountEntity a
  WHERE a.id = :accountId AND a.type = :accountType
  """,
  )
  fun existsAccountByIdAndType(
    @Param("accountId") accountId: UUID,
    @Param("accountType") accountType: AccountType = AccountType.PRISON,
  ): Boolean

  fun getPostingsBySubAccounts(
    accountId: UUID,
    page: Pageable,
    subAccounts: List<UUID>,
    startDate: Instant? = null,
    endDate: Instant? = null,
    credit: Boolean = false,
    debit: Boolean = false,
    description: String? = null,
  ): Page<PostingEntity> = if (existsAccountByIdAndType(accountId, AccountType.PRISON)) {
    getPostingsBySubAccountsForPrison(
      accountId = accountId,
      page = page,
      subAccounts = subAccounts,
      startDate = startDate,
      endDate = endDate,
      credit = credit,
      debit = debit,
      description = description,
    )
  } else {
    getPostingsBySubAccountsPrisoner(
      accountId = accountId,
      page = page,
      subAccounts = subAccounts,
      startDate = startDate,
      endDate = endDate,
      credit = credit,
      debit = debit,
      description = description,
    )
  }

  // TODO we probably want another repo function here which parameters exactly like the getPostingsBySubAccounts
  // that function will then get the account from the repo and if its a prison account call getPostingsBySubAccountsForPrison other wise call getPostingsBySubAccounts
  // the tests then should only test this top level function.
  //
  // Add another test to make sure the the correct repo function is being called prison or prisoner.
  //
  // Also make sure the return data is the same, make the same transactions and then mock existsAccountByIdAndType() to return either prison or prisoner, transactions should mostly be the same.
  //
  // getPostingsBySubAccountsForPrison will be more optimized as we dont care about posting balances



  fun getPostingsBySubAccountsForPrison(
    accountId: UUID,
    page: Pageable,
    subAccounts: List<UUID>,
    startDate: Instant? = null,
    endDate: Instant? = null,
    credit: Boolean = false,
    debit: Boolean = false,
    description: String? = null,
  ): Page<PostingEntity> {
    val spec = Specification.allOf(
      PostingsSpecification.bySubAccountIds(subAccounts),
      PostingsSpecification.createdBetween(startDate, endDate),
      PostingsSpecification.byPostingType(credit, debit),
      PostingsSpecification.byDescription(description),
    )
    // We query for the slice and count separately to reduce query time by making the count a much simpler query.
    val slice = findBy<PostingEntity, MutableList<PostingEntity>>(spec) { query ->
      query
        .sortBy(page.sort)
        .limit(page.pageSize)
        .scroll(page.toScrollPosition())
        .toList()
    }

    var count: Int
    if (subAccounts.size == 1) {
      count = countAllBySubAccountEntityId(subAccounts.first())
    } else {
      count = countAllBySubAccountEntityParentAccountEntityId(accountId)
    }

    return PageImpl(slice, page, count.toLong())
  }
  fun countAllBySubAccountEntityId(subAccountId: UUID): Int

  fun countAllBySubAccountEntityParentAccountEntityId(parentAccountId: UUID): Int

  @EntityGraph(attributePaths = [])
  @Query(
    """
      select
         new uk.gov.justice.digital.hmpps.prisonerfinancegeneralledgerapi.models.responses
            .StatementEntryOppositePostingResponse(
               p.id,
               op.id,
               op.createdBy,
               op.createdAt,
               op.type,
               op.amount,
               op.subAccountEntity.parentAccountEntity.reference,
               op.subAccountEntity.parentAccountEntity.type
            )
        from PostingEntity p
        join PostingEntity op
            on p.type != op.type and
               p.transactionEntity = op.transactionEntity
        where p.id in :postingIds
    """,
  )
  fun findOppositePostings(postingIds: List<UUID>): List<StatementEntryOppositePostingResponse>

  @EntityGraph(
    attributePaths = [
      "transactionEntity",
      "subAccountEntity",
      "subAccountEntity.parentAccountEntity",
      "subAccountEntity.parentAccountEntity.subAccounts",
      "postingBalanceEntity",
    ],
  )
  @Query(
    """
        SELECT p
        FROM PostingEntity AS p
        WHERE 
            p.postingBalanceEntity IS NULL AND 
            p.subAccountEntity.parentAccountEntity.id = :accountId
        ORDER BY p.transactionEntity.timestamp, p.transactionEntity.entrySequence, p.entrySequence, p.id
        LIMIT 1
      """,
  )
  fun getFirstMissingPostingBalanceByAccountId(accountId: UUID): PostingEntity?

  @Query(
    """
        SELECT p
        FROM PostingEntity p
        WHERE p.subAccountEntity.parentAccountEntity.id = :accountId
          AND (
            p.transactionEntity.timestamp > :timestamp OR
            (p.transactionEntity.timestamp = :timestamp AND p.transactionEntity.entrySequence > :transSeq) OR
            (p.transactionEntity.timestamp = :timestamp AND p.transactionEntity.entrySequence = :transSeq AND p.entrySequence > :postSeq) OR
            (p.transactionEntity.timestamp = :timestamp AND p.transactionEntity.entrySequence = :transSeq AND p.entrySequence = :postSeq AND p.id > :id)
          )
        ORDER BY p.transactionEntity.timestamp ASC, 
                 p.transactionEntity.entrySequence ASC, 
                 p.entrySequence ASC, 
                 p.id ASC
        """,
  )
  fun findAllPostingsAfter(
    @Param("accountId") accountId: UUID,
    @Param("timestamp") timestamp: Instant,
    @Param("transSeq") transSeq: Long,
    @Param("postSeq") postSeq: Long,
    @Param("id") id: UUID,
  ): List<PostingEntity>

  @Query("SELECT p FROM PostingEntity p WHERE p.subAccountEntity.id = :subAccountId")
  fun getPostingsForSubAccountId(@Param("subAccountId") subAccountId: UUID): List<PostingEntity>

  @Query("SELECT p FROM PostingEntity p WHERE p.subAccountEntity.id = :subAccountId AND p.transactionEntity.timestamp > :dateTime")
  fun getPostingsForSubAccountIdAfterDateTime(@Param("subAccountId") subAccountId: UUID, @Param("dateTime") dateTime: Instant): List<PostingEntity>

  @Query(
    """
    SELECT p FROM PostingEntity p 
    WHERE 
        p.subAccountEntity.parentAccountEntity.id = :accountId AND
        p.transactionEntity.timestamp > :dateTime
    order by p.transactionEntity.timestamp, p.transactionEntity.entrySequence, p.entrySequence, p.id
    limit 1
    """,
  )
  fun getFirstPostingForAccountIdAfterDateTime(accountId: UUID, dateTime: Instant): PostingEntity?

  fun getBalanceForSubAccount(subAccountId: UUID, latestStatementBalanceDateTime: Instant? = null): Long {
    lateinit var postingsForSubAccount: List<PostingEntity>

    if (latestStatementBalanceDateTime == null) {
      postingsForSubAccount = getPostingsForSubAccountId(subAccountId)
    } else {
      postingsForSubAccount = getPostingsForSubAccountIdAfterDateTime(subAccountId, latestStatementBalanceDateTime)
    }

    val balance = calculateBalanceFromPostings(postingsForSubAccount)

    return balance
  }

  fun calculateBalanceFromPostings(postings: List<PostingEntity>): Long {
    val balance = postings.fold(0L) { acc, posting -> acc + (if (posting.type == PostingType.CR) posting.amount else -posting.amount) }
    return balance
  }

  @Query(
    """
WITH qualifying_transactions AS (  
SELECT p.transaction_id  
FROM postings p 
JOIN sub_accounts sa ON sa.sub_account_id = p.sub_account_id  
WHERE sa.account_id IN (:prisonerId, :prisonId)  
GROUP BY p.transaction_id  
HAVING COUNT(DISTINCT sa.account_id) = 2)  
SELECT COALESCE(SUM(
     CASE
         WHEN p.type = 'CR' THEN p.amount   
         WHEN p.type = 'DR' THEN -p.amount
         ELSE 0
      END
        ), 0) AS balance  
FROM postings p 
JOIN sub_accounts sa ON sa.sub_account_id = p.sub_account_id  
JOIN qualifying_transactions qt ON qt.transaction_id = p.transaction_id  
WHERE sa.account_id = :prisonerId
""",
    nativeQuery = true,
  )
  fun getBalanceForAPrisonerAtAPrison(@Param("prisonId") prisonId: UUID, @Param("prisonerId") prisonerId: UUID): Long
}
