package com.example.proyectofinal10

import android.content.Intent
import android.os.Bundle
import android.util.Base64
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import java.security.MessageDigest
import java.security.SecureRandom
import android.os.CountDownTimer

class LoginActivity : AppCompatActivity() {

    private lateinit var etName: EditText
    private lateinit var etPassword: EditText
    private lateinit var etConfirmPassword: EditText
    private lateinit var passwordPanel: View
    private lateinit var confirmPanel: View

    private lateinit var tvMessage: TextView

    private lateinit var btnAction: Button
    private lateinit var btnNewUser: Button

    private lateinit var btnShowPassword: ImageButton
    private lateinit var btnShowConfirm: ImageButton

    private var isCreatingUser = false
    private var lockTimer: CountDownTimer? = null
    private lateinit var secureStorage: SecureStorage

    private val preferences by lazy {
        getSharedPreferences("FaceRecognition", MODE_PRIVATE)
    }

    private val KEY_HASH = "password_hash"
    private val KEY_SALT = "password_salt"
    private val KEY_USERNAME = "username"
    private val KEY_FAILED_ATTEMPTS = "failed_attempts"
    private val KEY_LOCK_UNTIL = "lock_until"

    private val MAX_ATTEMPTS = 3
    private val LOCK_DURATION = 30_000L // 30 segundos

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)
        secureStorage = SecureStorage(this)

        etName = findViewById(R.id.etName)
        etPassword = findViewById(R.id.etPassword)
        etConfirmPassword = findViewById(R.id.etConfirmPassword)

        tvMessage = findViewById(R.id.tvMessage)

        btnAction = findViewById(R.id.btnAction)
        btnNewUser = findViewById(R.id.btnNewUser)

        btnShowPassword = findViewById(R.id.btnShowPassword)
        btnShowConfirm = findViewById(R.id.btnShowConfirm)


        // Inicializar los paneles
        passwordPanel = findViewById(R.id.passwordPanel)
        confirmPanel = findViewById(R.id.confirmPanel)

// Comprobar si existe un usuario
        val savedPassword = secureStorage.get(KEY_HASH)

        isCreatingUser = savedPassword == null

        updateScreen()

        // Botón principal
        btnAction.setOnClickListener {

            if (isCreatingUser) {
                createUser()
            } else {
                checkLogin()
            }
        }

        // Crear un usuario nuevo
        btnNewUser.setOnClickListener {

            if (isCreatingUser) {
                isCreatingUser = false
            } else {
                isCreatingUser = true
            }

            etName.text.clear()
            etPassword.text.clear()
            etConfirmPassword.text.clear()

            updateScreen()
            checkLockStatus()
        }

        // Mostrar u ocultar contraseña
        btnShowPassword.setOnClickListener {
            togglePassword(etPassword, btnShowPassword)
        }

        // Mostrar u ocultar confirmación
        btnShowConfirm.setOnClickListener {
            togglePassword(etConfirmPassword, btnShowConfirm)
        }
        etPassword = findViewById(R.id.etPassword)

        passwordPanel = findViewById(R.id.passwordPanel)

        confirmPanel = findViewById(R.id.confirmPanel)
        etPassword.setOnFocusChangeListener { _, hasFocus ->
            passwordPanel.isSelected = hasFocus
        }

        etConfirmPassword.setOnFocusChangeListener { _, hasFocus ->
            confirmPanel.isSelected = hasFocus
        }
    }

    // Actualizar la pantalla

    private fun updateScreen() {

        if (isCreatingUser) {

            tvMessage.text = "CREAR NUEVO USUARIO"

            // Mostrar confirmación
            confirmPanel.visibility = View.VISIBLE

            btnAction.text = "CREAR CUENTA"

            if (preferences.getString(KEY_HASH, null) == null) {

                btnNewUser.visibility = View.GONE

            } else {

                btnNewUser.visibility = View.VISIBLE
                btnNewUser.text = "VOLVER AL INICIO DE SESIÓN"
            }

        } else {

            tvMessage.text = "INICIAR SESIÓN"

            // Ocultar confirmación
            confirmPanel.visibility = View.GONE

            btnAction.text = "INGRESAR"

            btnNewUser.visibility = View.VISIBLE
            btnNewUser.text = "CREAR NUEVO USUARIO"

            // Mostrar nombre guardado
            val savedName = secureStorage.get(KEY_USERNAME)
                ?: preferences.getString(KEY_USERNAME, "")

            etName.setText(savedName)
        }
    }


    // Crear usuario

    private fun createUser() {

        // Obtener los datos de los campos
        val name = etName.text.toString().trim()
        val password = etPassword.text.toString()
        val confirmation = etConfirmPassword.text.toString()

        // Validar nombre
        if (name.isEmpty()) {
            showToast("Escribe el nombre del usuario")
            return
        }

        // Validar contraseña
        if (password.length < 6) {
            showToast("La contraseña debe tener mínimo 6 caracteres")
            return
        }

        // Confirmar contraseña
        if (password != confirmation) {
            showToast("Las contraseñas no coinciden")
            return
        }

        // Crear una sal aleatoria
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)

        // Generar hash de la contraseña
        val passwordHash = generateHash(password, salt)

        // Guardar los datos cifrados
        val savedName = secureStorage.save(KEY_USERNAME, name)

        val savedHash = secureStorage.save(KEY_HASH, passwordHash)

        val savedSalt = secureStorage.save(
            KEY_SALT,
            Base64.encodeToString(salt, Base64.NO_WRAP)
        )

        // Comprobar que se guardaron correctamente
        if (savedName && savedHash && savedSalt) {

            // Eliminar datos antiguos
            preferences.edit()
                .remove(KEY_USERNAME)
                .remove(KEY_HASH)
                .remove(KEY_SALT)
                .apply()

            secureStorage.remove("registered_embedding")

            clearFailedAttempts()

            showToast("Usuario creado correctamente")

            openMainActivity()

        } else {

            // Eliminar datos parciales si ocurre un error
            secureStorage.remove(KEY_USERNAME)
            secureStorage.remove(KEY_HASH)
            secureStorage.remove(KEY_SALT)

            showToast("No se pudo guardar el usuario")
        }
    }


    // Comprobar inicio de sesión
    private fun checkLogin() {

        // Comprobar si existe un bloqueo activo
        val lockUntil = preferences.getLong(KEY_LOCK_UNTIL, 0L)
        val currentTime = System.currentTimeMillis()

        if (currentTime < lockUntil) {
            val remaining = (lockUntil - currentTime + 999) / 1000
            showToast("Intenta nuevamente en $remaining segundos")
            return
        }

        // Si el bloqueo ya terminó, reiniciar el contador
        if (lockUntil != 0L) {
            clearFailedAttempts()
        }

        val name = etName.text.toString().trim()
        val password = etPassword.text.toString()

        val savedName = secureStorage.get(KEY_USERNAME)
        val savedHash = secureStorage.get(KEY_HASH)
        val savedSalt = secureStorage.get(KEY_SALT)

        if (name.isEmpty() || password.isEmpty()) {
            showToast("Completa todos los campos")
            return
        }

        if (savedName == null || savedHash == null || savedSalt == null) {
            showToast("No existe un usuario registrado")
            return
        }

        val salt = Base64.decode(savedSalt, Base64.NO_WRAP)
        val enteredHash = generateHash(password, salt)

        // Comprobar nombre y contraseña
        if (name == savedName &&
            MessageDigest.isEqual(
                enteredHash.toByteArray(),
                savedHash.toByteArray()
            )
        ) {

            // Inicio de sesión correcto
            clearFailedAttempts()
            openMainActivity()

        } else {

            // Registrar intento fallido
            registerFailedAttempt()

            etPassword.text.clear()
        }
    }

    // Registrar un intento fallido
    private fun registerFailedAttempt() {

        var attempts = preferences.getInt(KEY_FAILED_ATTEMPTS, 0)

        attempts++

        if (attempts >= MAX_ATTEMPTS) {

            // Calcular cuándo termina el bloqueo
            val lockUntil = System.currentTimeMillis() + LOCK_DURATION

            preferences.edit()
                .putLong(KEY_LOCK_UNTIL, lockUntil)
                .putInt(KEY_FAILED_ATTEMPTS, attempts)
                .apply()

            showToast("Demasiados intentos")

            // Iniciar cuenta regresiva
            startLockCountdown(lockUntil)

        } else {

            preferences.edit()
                .putInt(KEY_FAILED_ATTEMPTS, attempts)
                .apply()

            val remaining = MAX_ATTEMPTS - attempts

            showToast(
                "Nombre o contraseña incorrectos. Intentos restantes: $remaining"
            )
        }
    }


    // Reiniciar los intentos fallidos
    private fun clearFailedAttempts() {

        preferences.edit()
            .remove(KEY_FAILED_ATTEMPTS)
            .remove(KEY_LOCK_UNTIL)
            .apply()
    }
    // Comprobar si existe un bloqueo activo
    private fun checkLockStatus() {

        val lockUntil = preferences.getLong(KEY_LOCK_UNTIL, 0L)
        val currentTime = System.currentTimeMillis()

        if (currentTime < lockUntil) {

            startLockCountdown(lockUntil)

        } else if (lockUntil != 0L) {

            clearFailedAttempts()
        }
    }


    // Iniciar la cuenta regresiva
    private fun startLockCountdown(lockUntil: Long) {

        // Cancelar temporizador anterior
        lockTimer?.cancel()

        // Deshabilitar botones
        btnAction.isEnabled = false
        btnNewUser.isEnabled = false

        lockTimer = object : CountDownTimer(
            lockUntil - System.currentTimeMillis(),
            1000
        ) {

            override fun onTick(millisUntilFinished: Long) {

                val seconds = (millisUntilFinished + 999) / 1000

                btnAction.text = "BLOQUEADO: ${seconds}s"
            }

            override fun onFinish() {

                clearFailedAttempts()

                btnAction.isEnabled = true
                btnNewUser.isEnabled = true

                btnAction.text = if (isCreatingUser) {
                    "CREAR CUENTA"
                } else {
                    "INGRESAR"
                }

                showToast("Ya puedes intentar ingresar nuevamente")
            }

        }.start()
    }

    // Mostrar u ocultar contraseña
    private fun togglePassword(
        editText: EditText,
        button: ImageButton
    ) {

        if (editText.transformationMethod is PasswordTransformationMethod) {

            editText.transformationMethod =
                HideReturnsTransformationMethod.getInstance()

            button.setImageResource(R.drawable.ic_eye_off)

        } else {

            editText.transformationMethod =
                PasswordTransformationMethod.getInstance()

            button.setImageResource(R.drawable.ic_eye)
        }

        editText.setSelection(editText.text.length)
    }

    // Generar hash SHA-256
    private fun generateHash(
        password: String,
        salt: ByteArray
    ): String {

        val digest = MessageDigest.getInstance("SHA-256")

        digest.update(salt)

        val hash = digest.digest(
            password.toByteArray(Charsets.UTF_8)
        )

        return hash.joinToString("") {
            "%02x".format(it)
        }
    }

    // Abrir reconocimiento facial
    private fun openMainActivity() {

        val intent = Intent(this, MainActivity::class.java)

        startActivity(intent)

        finish()
    }

    private fun showToast(message: String) {

        Toast.makeText(
            this,
            message,
            Toast.LENGTH_SHORT
        ).show()
    }
    override fun onDestroy() {
        lockTimer?.cancel()
        super.onDestroy()
    }
}
