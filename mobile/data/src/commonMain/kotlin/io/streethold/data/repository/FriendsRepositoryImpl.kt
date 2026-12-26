package io.streethold.data.repository

import io.streethold.contracts.api.friends.FriendsDto
import io.streethold.contracts.api.friends.GhostDto
import io.streethold.contracts.api.friends.InviteDto
import io.streethold.contracts.api.friends.PeopleDto
import io.streethold.data.api.FitApi
import io.streethold.domain.FriendsRepository
import io.streethold.domain.Outcome

class FriendsRepositoryImpl(private val api: FitApi) : FriendsRepository {
    override suspend fun get(): Outcome<FriendsDto> = apiCall { api.friends() }

    override suspend fun invite(): Outcome<InviteDto> = apiCall { api.invite() }

    override suspend fun add(code: String): Outcome<FriendsDto> = apiCall { api.addFriend(code) }

    override suspend fun remove(id: String): Outcome<FriendsDto> = apiCall { api.removeFriend(id) }

    override suspend fun shareRuns(on: Boolean, racing: Boolean?): Outcome<FriendsDto> = apiCall { api.shareRuns(on, racing) }

    override suspend fun say(runId: String, text: String, to: String?): Outcome<FriendsDto> = apiCall { api.sayUnderRun(runId, text, to) }

    override suspend fun likers(runId: String): Outcome<PeopleDto> = apiCall { api.likers(runId) }

    override suspend fun commentLikers(commentId: String): Outcome<PeopleDto> = apiCall { api.commentLikers(commentId) }

    override suspend fun cheerComment(commentId: String, on: Boolean): Outcome<FriendsDto> = apiCall { api.cheerComment(commentId, on) }

    override suspend fun resay(commentId: String, text: String): Outcome<FriendsDto> = apiCall { api.changeComment(commentId, text) }

    override suspend fun unsay(commentId: String): Outcome<FriendsDto> = apiCall { api.removeComment(commentId) }

    override suspend fun ghost(runId: String): Outcome<GhostDto> = apiCall { api.ghost(runId) }

    override suspend fun cheer(runId: String, on: Boolean): Outcome<FriendsDto> = apiCall { api.cheer(runId, on) }

    override suspend fun startCrew(name: String): Outcome<FriendsDto> = apiCall { api.startCrew(name) }

    override suspend fun crew(id: String?): Outcome<FriendsDto> = apiCall { api.crew(id) }
}
