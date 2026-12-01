package pt.ismai.farol.data.remote

import pt.ismai.farol.data.remote.dto.CveDbResponse
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path

interface CveDbApi {
    /** 404 = the database does not know this CVE. */
    @GET("cve/{id}")
    suspend fun cve(@Path("id") id: String): Response<CveDbResponse>

    companion object {
        const val BASE_URL = "https://cvedb.shodan.io/"
    }
}
