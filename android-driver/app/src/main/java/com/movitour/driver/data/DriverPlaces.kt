package com.movitour.driver.data

import com.movitour.driver.AUTH_HOST
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal data class PlaceOption(val id:String,val title:String)
internal suspend fun placesRequest(token:String, ride:String, session:String, input:String?, place:String?, center:RoutePoint?):JSONObject =
    withContext(Dispatchers.IO) {
        val payload=JSONObject().put("ride",ride).put("session",session)
        if (place!=null) payload.put("place",place)
        else {
            payload.put("input",input)
            if(center!=null) payload.put("lat",center.latitude).put("lng",center.longitude)
        }
        val connection=URL("$AUTH_HOST/functions/v1/movitour-lugares-conductor").openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects=false
            connection.requestMethod="POST"
            connection.connectTimeout=4500
            connection.readTimeout=8500
            connection.setRequestProperty("Authorization","Bearer $token")
            connection.setRequestProperty("Content-Type","application/json")
            connection.doOutput=true
            connection.outputStream.use { it.write(payload.toString().toByteArray()) }
            check(connection.responseCode==200)
            JSONObject(connection.inputStream.bufferedReader().use{it.readText()})
        } finally { connection.disconnect() }
    }
