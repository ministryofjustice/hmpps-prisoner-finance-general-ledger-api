package uk.gov.justice.digital.hmpps.prisonerfinancegeneralledgerapi.jpa.repositories

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.TestPropertySource
import uk.gov.justice.digital.hmpps.prisonerfinancegeneralledgerapi.ContainersConfig
import uk.gov.justice.digital.hmpps.prisonerfinancegeneralledgerapi.jpa.helpers.RepoTestHelpers

@DataJpaTest
@Import(RepoTestHelpers::class, ContainersConfig::class)
@TestPropertySource(
  properties = [
    "spring.flyway.locations=classpath:db/migrations/common",
  ],
)
class RepoTestBase {
  @Autowired lateinit var repoTestHelpers: RepoTestHelpers
}
