package ru.ravel.ultunneladminpanel.controller

import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import ru.ravel.ultunneladminpanel.dto.ChangeServerIpRequest
import ru.ravel.ultunneladminpanel.dto.ProxyBulkRequest
import ru.ravel.ultunneladminpanel.dto.UserEnabledRequest
import ru.ravel.ultunneladminpanel.dto.UserProxyTypeHost
import ru.ravel.ultunneladminpanel.model.Proxy
import ru.ravel.ultunneladminpanel.model.ProxyServer
import ru.ravel.ultunneladminpanel.model.User
import ru.ravel.ultunneladminpanel.model.config.ConfigTemplate
import ru.ravel.ultunneladminpanel.model.config.ConfigTemplateWithServers
import ru.ravel.ultunneladminpanel.service.ProxyServerService
import ru.ravel.ultunneladminpanel.service.UserService


@RestController
@RequestMapping("/api/v1")
@CrossOrigin
class ApiController(
	val proxyServerService: ProxyServerService,
	val userService: UserService,
	val objectMapper: ObjectMapper,
) {

	@GetMapping("/get-all-servers")
	fun getAllServers(): ResponseEntity<Any> {
		return ResponseEntity.ok().body(proxyServerService.getAllServers())
	}

	@PostMapping("/add-new-server")
	fun addServer(
		@RequestBody proxyServer: ProxyServer,
	): ResponseEntity<Any> {
		return ResponseEntity.ok().body(proxyServerService.addNewServer(proxyServer))
	}

	@PostMapping("/edit-server")
	fun editServer(
		@RequestBody proxyServer: ProxyServer,
	): ResponseEntity<Any> {
		return ResponseEntity.ok().body(proxyServerService.editServer(proxyServer))
	}


	/**
	 * Changes the address users connect to and rewrites it in every link and config
	 * already issued to them. An empty serverIp puts the server's host back.
	 */
	@PostMapping("/change-server-ip")
	fun changeServerIp(
		@RequestBody request: ChangeServerIpRequest,
	): ResponseEntity<Any> {
		return ResponseEntity.ok().body(proxyServerService.changeServerIp(request.serverId, request.serverIp))
	}

	@PostMapping("/auto-configure-speedtest/{serverId}")
	fun autoConfigureSpeedtest(
		@PathVariable serverId: Long,
	): ResponseEntity<Any> {
		return ResponseEntity.ok().body(proxyServerService.autoConfigureSpeedtest(serverId))
	}

	data class SetServerHiddenRequest(val serverId: Long, val hidden: Boolean)

	@PostMapping("/set-server-hidden")
	fun setServerHidden(
		@RequestBody request: SetServerHiddenRequest,
	): ResponseEntity<Any> {
		return ResponseEntity.ok().body(proxyServerService.setServerHidden(request.serverId, request.hidden))
	}


	@DeleteMapping("/delete-server/{serverId}")
	fun deleteServer(
		@PathVariable serverId: Long,
	): ResponseEntity<Void> {
		proxyServerService.deleteServer(serverId)
		return ResponseEntity.noContent().build()
	}


	@DeleteMapping("/delete-proxy/{proxyId}")
	fun deleteProxy(
		@PathVariable proxyId: Long,
	): ResponseEntity<Void> {
		proxyServerService.deleteProxy(proxyId)
		return ResponseEntity.noContent().build()
	}


	@PostMapping("/add-proxy-to/{proxyServerId}")
	fun addProxyToServer(
		@PathVariable proxyServerId: Long,
		@RequestBody proxy: Proxy,
	): ResponseEntity<Any> {
		return ResponseEntity.ok().body(proxyServerService.addProxyToServer(proxyServerId, proxy))
	}


	@GetMapping("/get-all-users")
	fun getAllUsers(): ResponseEntity<Any> {
		return ResponseEntity.ok().body(userService.getAllUsers())
	}


	@PostMapping("/add-new-user")
	fun addNewUser(
		@RequestBody user: User,
	): ResponseEntity<Any> {
		return ResponseEntity.ok().body(userService.addNewUser(user))
	}


	@PostMapping("/edit-user")
	fun editUser(
		@RequestBody user: User,
	): ResponseEntity<Any> {
		return ResponseEntity.ok().body(userService.editUser(user))
	}


	@PostMapping("/set-user-enabled")
	fun setUserEnabled(
		@RequestBody request: UserEnabledRequest,
	): ResponseEntity<Any> {
		return ResponseEntity.ok().body(userService.setUserEnabled(request.userId, request.isEnabled))
	}


	@PostMapping("/regenerate-secret-key/{userId}")
	fun regenerateSecretKey(
		@PathVariable userId: Long,
	): ResponseEntity<Any> {
		return ResponseEntity.ok().body(userService.regenerateSecretKey(userId))
	}


	@PostMapping("/add-proxy-to-user")
	fun addProxyToUser(
		@RequestBody userProxyTypeHost: UserProxyTypeHost,
	): ResponseEntity<Any> {
		/* fillFields as /get-all-users does it: without it the fresh config reaches the UI
		   with no url, and the card looks empty until the page is reloaded. */
		val configData = userService.addProxyToUser(userProxyTypeHost).fillFields()
		return ResponseEntity.ok().body(configData)
	}


	@PostMapping("/add-proxy-to-all-users")
	fun addProxyToAllUsers(
		@RequestBody request: ProxyBulkRequest,
	): ResponseEntity<Any> {
		return ResponseEntity.ok().body(userService.addProxyToAllUsers(request))
	}


	@DeleteMapping("/delete-proxy-from-all-users")
	fun deleteProxyFromAllUsers(
		@RequestBody request: ProxyBulkRequest,
	): ResponseEntity<Any> {
		return ResponseEntity.ok().body(userService.deleteProxyFromAllUsers(request))
	}


	@DeleteMapping("/delete-proxy-from-user")
	fun deleteProxyFromUser(
		@RequestBody userProxyTypeHost: UserProxyTypeHost,
	): ResponseEntity<Void> {
		userService.deleteProxyFromUser(userProxyTypeHost)
		return ResponseEntity.noContent().build()
	}


	@GetMapping("/get-users-proxies")
	fun getUsersProxyServers(@RequestParam secretKey: String): ResponseEntity<Any> {
		return ResponseEntity.ok().body(proxyServerService.getProxyServer(secretKey))
	}


	@GetMapping("/get-users-proxy-servers-singbox")
	fun getUsersProxyServersSingbox(
		@RequestParam secretKey: String,
		@RequestParam platform: String = "",
		response: HttpServletResponse,
	): ResponseEntity<Any> {
		val speedtestBases = proxyServerService.speedtestBaseUrls()
		val configTemplateWithServers = proxyServerService.getProxyServer(secretKey)
			.groupBy { it.serverName to speedtestBases[it.proxy?.id] }
			.map { (source, configs) ->
                val (serverName, speedtestBaseUrl) = source
				val strings = configs.map { config ->
					ConfigTemplate.getConfig(config, platform)
				}
				val configTemplateWithServers = ConfigTemplateWithServers(serverName ?: "null", strings, speedtestBaseUrl)
				return@map objectMapper.writeValueAsString(configTemplateWithServers)
			}
		val filename = "configs.json"
		response.contentType = "application/json"
		response.setHeader("Content-Disposition", "attachment; filename=\"$filename\"")
		response.outputStream.use { output ->
			output.write("[${configTemplateWithServers.joinToString(",\n")}]".toByteArray())
		}
		return ResponseEntity.ok().build()
	}


}