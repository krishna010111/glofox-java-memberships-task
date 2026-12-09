package com.glofox.memberships.service;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Component;

/**
 * One lock per member, so the "check for an overlapping unlimited membership, then record a pending
 * one" step cannot interleave for the same member. Different members never block each other.
 */
@Component
public class MemberLocks {

	private final ConcurrentMap<String, ReentrantLock> locks = new ConcurrentHashMap<>();

	public ReentrantLock lockFor(String memberKey) {
		return locks.computeIfAbsent(memberKey, key -> new ReentrantLock());
	}
}
