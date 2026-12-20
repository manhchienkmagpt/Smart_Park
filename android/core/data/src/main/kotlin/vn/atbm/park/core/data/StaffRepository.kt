package vn.atbm.park.core.data

import vn.atbm.park.core.model.CrowdLevel
import vn.atbm.park.core.model.QueueEntry
import vn.atbm.park.core.model.Ride
import vn.atbm.park.core.model.RideQueueSummary
import vn.atbm.park.core.model.ScanAction
import vn.atbm.park.core.model.ScanResult
import vn.atbm.park.core.network.ParkApi
import vn.atbm.park.core.network.dto.CrowdLevelRequest
import vn.atbm.park.core.network.dto.ScanRequest
import javax.inject.Inject

interface StaffRepository {
    suspend fun scan(token: String, action: ScanAction, rideId: Long?): Result<ScanResult>
    suspend fun rideQueue(rideId: Long): Result<RideQueueSummary>
    suspend fun callNext(rideId: Long): Result<List<QueueEntry>>
    suspend fun updateCrowdLevel(rideId: Long, level: CrowdLevel): Result<Ride>
}

internal class DefaultStaffRepository @Inject constructor(private val api: ParkApi) : StaffRepository {
    override suspend fun scan(token: String, action: ScanAction, rideId: Long?) =
        apiCall { api.scan(ScanRequest(token.trim(), action.name, rideId)).toModel() }
    override suspend fun rideQueue(rideId: Long) = apiCall { api.rideQueue(rideId).toModel() }
    override suspend fun callNext(rideId: Long) = apiCall { api.callNext(rideId).called.map { it.toModel() } }
    override suspend fun updateCrowdLevel(rideId: Long, level: CrowdLevel) =
        apiCall { api.updateCrowdLevel(rideId, CrowdLevelRequest(level.name)).toModel() }
}
