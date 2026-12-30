"use client";

import { createContext, useContext, useEffect, useState, useCallback } from "react";
import {
  browserLocalPersistence,
  getRedirectResult,
  onAuthStateChanged,
  setPersistence,
  signInWithPopup,
  signInWithRedirect,
  signOut as firebaseSignOut,
} from "firebase/auth";
import { createGoogleProvider, getFirebaseAuth, isFirebaseConfigured } from "@/lib/firebase";
import {
  API_BASE_URL,
  STORAGE_KEYS,
  clearTokens,
  exchangeFirebaseIdToken,
  getAccessToken,
  refreshSession,
} from "@/lib/api";
import { realtimeSync } from "@/lib/realtime";
import type { UserResponse } from "@/lib/types";

interface AuthContextValue {
  user: UserResponse | null;
  loading: boolean;
  error: string | null;
  signInWithGoogle: () => Promise<void>;
  signOut: () => Promise<void>;
  configured: boolean;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [user, setUser] = useState<UserResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const configured = isFirebaseConfigured();

  const readCachedUser = (): UserResponse | null => {
    try {
      const raw = localStorage.getItem(STORAGE_KEYS.user);
      return raw ? (JSON.parse(raw) as UserResponse) : null;
    } catch {
      return null;
    }
  };

  useEffect(() => {
    const auth = getFirebaseAuth();
    if (!auth) {
      setLoading(false);
      return;
    }

    let unsubscribe = () => {};
    setPersistence(auth, browserLocalPersistence).finally(async () => {
      try {
        const redirectRes = await getRedirectResult(auth);
        if (redirectRes?.user) {
          const idToken = await redirectRes.user.getIdToken(true);
          const session = await exchangeFirebaseIdToken(idToken);
          setUser(session.user);
          realtimeSync.start();
          setLoading(false);
          return;
        }
      } catch (err) {
        setError(err instanceof Error ? err.message : "Google redirect sign-in failed.");
      }

      unsubscribe = onAuthStateChanged(auth, async (fbUser) => {
        if (!fbUser) {
          const ok = await refreshSession();
          const cached = ok ? readCachedUser() : null;
          setUser(cached);
          if (cached) realtimeSync.start();
          else realtimeSync.stop();
          setLoading(false);
          return;
        }

        const cached = readCachedUser();
        if (cached && getAccessToken()) {
          setUser(cached);
          realtimeSync.start();
          setLoading(false);
          return;
        }

        try {
          const idToken = await fbUser.getIdToken();
          const session = await exchangeFirebaseIdToken(idToken);
          setUser(session.user);
          realtimeSync.start();
        } catch (err) {
          setError(err instanceof Error ? err.message : "Failed to verify session.");
          clearTokens();
          setUser(null);
        } finally {
          setLoading(false);
        }
      });
    });

    return () => {
      unsubscribe();
      realtimeSync.stop();
    };
  }, []);

  const signInWithGoogle = useCallback(async () => {
    setError(null);
    const auth = getFirebaseAuth();
    if (!auth) {
      setError("Firebase is not configured. Add NEXT_PUBLIC_FIREBASE_* values to web/.env.local.");
      return;
    }
    setLoading(true);
    const provider = createGoogleProvider();
    try {
      const isMobile = /Android|iPhone|iPad|iPod/i.test(navigator.userAgent);
      if (isMobile) {
        await signInWithRedirect(auth, provider);
        return;
      }
      const cred = await signInWithPopup(auth, provider);
      const idToken = await cred.user.getIdToken(true);
      const session = await exchangeFirebaseIdToken(idToken);
      setUser(session.user);
      realtimeSync.start();
    } catch (err: unknown) {
      const code = (err as { code?: string })?.code;
      if (code === "auth/popup-blocked") {
        await signInWithRedirect(auth, provider);
        return;
      }
      if (code !== "auth/popup-closed-by-user" && code !== "auth/cancelled-popup-request") {
        setError(err instanceof Error ? err.message : "Google sign-in failed.");
      }
    } finally {
      setLoading(false);
    }
  }, []);

  const signOut = useCallback(async () => {
    const token = getAccessToken();
    const refresh = localStorage.getItem(STORAGE_KEYS.refresh);
    if (token) {
      await fetch(`${API_BASE_URL}/auth/logout`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${token}`,
        },
        body: JSON.stringify({ refresh_token: refresh }),
      }).catch(() => {});
    }
    realtimeSync.stop();
    clearTokens();
    const auth = getFirebaseAuth();
    if (auth) await firebaseSignOut(auth).catch(() => {});
    setUser(null);
  }, []);

  return (
    <AuthContext.Provider value={{ user, loading, error, signInWithGoogle, signOut, configured }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error("useAuth must be used inside AuthProvider");
  return ctx;
}
