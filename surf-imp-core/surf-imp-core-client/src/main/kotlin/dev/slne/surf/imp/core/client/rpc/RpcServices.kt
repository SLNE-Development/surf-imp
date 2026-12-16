package dev.slne.surf.imp.core.client.rpc

import dev.slne.surf.imp.core.client.rabbit.rabbitApi
import dev.slne.surf.imp.core.rpc.GiftRpcService
import dev.slne.surf.imp.core.rpc.ScheduleRpcService

// Proxies to the microservice. Created on first use, so only after RabbitService.connect.
// Wrap calls in rpcCall to handle an unreachable microservice.

val giftRpc by lazy { rabbitApi.createRpcService<GiftRpcService>() }
val scheduleRpc by lazy { rabbitApi.createRpcService<ScheduleRpcService>() }
