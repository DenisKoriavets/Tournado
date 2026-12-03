import { Client, type StompSubscription } from '@stomp/stompjs'
import { useEffect, useRef } from 'react'

/**
 * Realtime updates over STOMP (ADR-0005): one shared connection to /ws, authenticated by the
 * session cookie during the handshake. Topics carry "something changed" signals; screens re-fetch
 * the REST resource, so a missed message only delays an update until the next fallback poll.
 */

type Listener = (body: unknown) => void

interface TopicEntry {
  listeners: Set<Listener>
  subscription: StompSubscription | null
}

const topics = new Map<string, TopicEntry>()
let client: Client | null = null

const realtimeDisabled = import.meta.env.MODE === 'test' || typeof WebSocket === 'undefined'

function brokerUrl(): string {
  const protocol = window.location.protocol === 'https:' ? 'wss' : 'ws'
  return `${protocol}://${window.location.host}/ws`
}

function dispatch(topic: string, rawBody: string) {
  const entry = topics.get(topic)
  if (!entry) return
  let body: unknown = rawBody
  try {
    body = JSON.parse(rawBody)
  } catch {
    // non-JSON payloads are passed through as text
  }
  entry.listeners.forEach((listener) => listener(body))
}

function subscribeEntry(topic: string, entry: TopicEntry) {
  if (!client?.connected || entry.subscription) return
  entry.subscription = client.subscribe(topic, (message) => dispatch(topic, message.body))
}

function ensureClient(): Client {
  if (client) return client
  client = new Client({
    brokerURL: brokerUrl(),
    reconnectDelay: 5000,
    heartbeatIncoming: 20000,
    heartbeatOutgoing: 20000,
    onConnect: () => {
      topics.forEach((entry, topic) => {
        entry.subscription = null
        subscribeEntry(topic, entry)
      })
    },
    onWebSocketClose: () => {
      topics.forEach((entry) => {
        entry.subscription = null
      })
    }
  })
  client.activate()
  return client
}

/**
 * Subscribes to a STOMP topic; returns the unsubscribe function. The connection is opened lazily on
 * the first subscription and closed when the last one goes away.
 */
export function subscribeTopic(topic: string, listener: Listener): () => void {
  if (realtimeDisabled) return () => {}
  let entry = topics.get(topic)
  if (!entry) {
    entry = { listeners: new Set(), subscription: null }
    topics.set(topic, entry)
  }
  entry.listeners.add(listener)
  ensureClient()
  subscribeEntry(topic, entry)

  return () => {
    const current = topics.get(topic)
    if (!current) return
    current.listeners.delete(listener)
    if (current.listeners.size > 0) return
    current.subscription?.unsubscribe()
    topics.delete(topic)
    if (topics.size === 0 && client) {
      void client.deactivate()
      client = null
    }
  }
}

/** React binding: calls the latest handler for every message on the topic (null topic = off). */
export function useRealtimeTopic(topic: string | null, handler: Listener): void {
  const handlerRef = useRef(handler)
  useEffect(() => {
    handlerRef.current = handler
  })
  useEffect(() => {
    if (!topic) return
    return subscribeTopic(topic, (body) => handlerRef.current(body))
  }, [topic])
}
