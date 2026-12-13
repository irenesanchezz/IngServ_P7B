package es.uniovi.amigos

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val locationFlow = application.createLocationFlow()

    private val _amigosList = MutableLiveData<List<Amigo>>()
    val amigosList: LiveData<List<Amigo>> = _amigosList

    private var userName: String? = null
    var userId: Int? = null

    init {
        Log.d("MainViewModel", "MainViewModel created")
        // Carga inicial única (ya sin polling)
        getAmigosList()
    }

    fun setUserName(name: String) {
        userName = name
        Log.d("MainViewModel", "Nombre de usuario establecido: $userName")

        viewModelScope.launch {
            try {
                val response = RetrofitClient.api.getAmigoByName(name)
                if (response.isSuccessful) {
                    val amigo = response.body()
                    if (amigo != null) {
                        userId = amigo.id
                        val token = FirebaseMessaging.getInstance().token.await()
                        Log.d("MainViewModel", "Usuario: $userName, Id: $userId, Token: $token")

                        // Enviamos el token al backend
                        val tokenResponse = RetrofitClient.api.updateAmigoDeviceToken(
                            amigo.id,
                            DeviceTokenPayload(token)
                        )
                        if (tokenResponse.isSuccessful) {
                            Log.d("MainViewModel", "Token actualizado en el servidor correctamente")
                        } else {
                            Log.e("MainViewModel", "Error HTTP al actualizar token: ${tokenResponse.code()}")
                        }
                    } else {
                        Log.e("MainViewModel", "Respuesta vacía al buscar el amigo '$name'")
                    }
                } else {
                    Log.e("MainViewModel", "Error HTTP al buscar '$name': ${response.code()}")
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Excepción al inicializar usuario/token: ${e.message}")
            }
        }
    }

    fun getAmigosList() {
        viewModelScope.launch {
            try {
                val response = RetrofitClient.api.getAmigos()
                if (!response.isSuccessful) {
                    Log.e("MainViewModel", "Error HTTP: ${response.code()}")
                    return@launch
                }
                val body = response.body()
                if (body == null) {
                    Log.e("MainViewModel", "La lista de amigos recibida es nula")
                    return@launch
                }
                _amigosList.value = body
                Log.d("MainViewModel", "Amigos: ${amigosList.value}")
            } catch (e: Exception) {
                Log.e("MainViewModel", "Excepción al obtener amigos: ${e.message}")
            }
        }
    }

    fun startLocationUpdates() {
        viewModelScope.launch {
            locationFlow.collect { result ->
                if (result is LocationResult.NewLocation) {
                    val location = result.location
                    Log.d("GPS", "Nueva ubicación: ${location.latitude}, ${location.longitude}")

                    userId?.let { idNoNulo ->
                        try {
                            val payload = LocationPayload(location.latitude, location.longitude)
                            val response = RetrofitClient.api.updateAmigoPosition(idNoNulo, payload)
                            if (response.isSuccessful) {
                                Log.d("GPS", "Posición actualizada en el servidor para ID $idNoNulo")
                            } else {
                                Log.e("GPS", "Error HTTP al actualizar posición: ${response.code()}")
                            }
                        } catch (e: Exception) {
                            Log.e("GPS", "Excepción al actualizar posición: ${e.message}")
                        }
                    }
                } else if (result is LocationResult.ProviderDisabled) {
                    Log.w("GPS", "El proveedor de GPS está desactivado.")
                } else if (result is LocationResult.PermissionDenied) {
                    Log.e("GPS", "Permiso de ubicación denegado.")
                }
            }
        }
    }
}