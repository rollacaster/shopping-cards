(ns tech.thomas-sojka.shopping-cards.firestore
  (:require ["firebase/firestore" :as firestore]
            [cljs-bean.core :refer [->js ->clj]]
            [clojure.spec.alpha :as s]
            [re-frame.core :refer [dispatch reg-fx]]
            [tech.thomas-sojka.shopping-cards.firebase :as firebase]))

(defonce db (atom nil))

(defn init []
  (reset! db (.getFirestore firestore firebase/app))
  (when goog.DEBUG
    (firestore/connectFirestoreEmulator @db "127.0.0.1" 8081)))
(defn get-doc [path id]
  (-> (firestore/getDoc (firestore/doc @db path id))
      (.then (fn [snap] (->clj (.data snap))))))

(defn delete-doc [path id]
  (firestore/deleteDoc (firestore/doc @db path id)))

(defn commit-batch! [database {:keys [sets updates merges]}]
  (let [batch (firestore/writeBatch database)]
    (doseq [[path id data] sets]
      (.set batch (firestore/doc database path id) (->js data)))
    ;; Firestore update paths reject slashes in literal ingredient field names.
    (doseq [[path id fields] merges]
      (.set batch (firestore/doc database path id) (->js fields) #js {:merge true}))
    (doseq [[path id fields] updates]
      (.update batch (firestore/doc database path id) (->js fields)))
    (.commit batch)))

(reg-fx :firestore/write-batch
  (fn [{:keys [on-success on-failure] :as writes}]
    (-> (js/Promise.resolve)
        (.then #(commit-batch! @db writes))
        (.then (fn [] (dispatch on-success))
               (fn [error] (dispatch (conj on-failure error)))))))

(reg-fx :firestore/add-doc
  (fn [{:keys [path data on-success on-failure spec key]}]
    {:pre [(s/valid? spec data)]}
    (-> (firestore/setDoc (firestore/doc (firestore/collection @db path) key)
                          (->js data))
        (.then (fn [] (when on-success (dispatch (conj on-success data)))))
        (.catch (fn [err] (when on-failure (dispatch (conj on-failure err))))))))

(defn update-doc [data path segment]
  (firestore/setDoc (firestore/doc (firestore/collection @db path) segment)
                    (->js data)))

(reg-fx :firestore/update-doc
  (fn [{:keys [path key data on-success on-failure spec]}]
    {:pre [(s/valid? spec data)]}
    (-> (update-doc data path key)
        (.then (fn [] (when on-success (dispatch on-success))))
        (.catch (fn [err] (when on-failure (dispatch (conj on-failure err))))))))

(reg-fx :firestore/update-docs
  (fn [{:keys [path data id on-success on-failure spec]}]
    {:pre [(s/valid? spec data)]}
    (doseq [d data]
      (-> (update-doc d path (id d))
          (.then (fn [] (when on-success (dispatch on-success))))
          (.catch (fn [err] (when on-failure (dispatch (conj on-failure err)))))))))

(reg-fx :firestore/remove-doc
  (fn [{:keys [path key on-success on-failure]}]
    (-> (firestore/deleteDoc (firestore/doc @db path key))
        (.then (fn [] (when on-success (dispatch (conj on-success)))))
        (.catch (fn [err] (when on-failure (dispatch (conj on-failure err))))))))

(reg-fx :firestore/snapshot
  (fn [{:keys [path on-success on-failure]}]
    (firestore/onSnapshot
     (firestore/query (firestore/collection @db path))
     (fn [snapshot]
       (let [data (volatile! [])]
         (.forEach snapshot (fn [doc] (vswap! data conj (-> doc .data (js->clj :keywordize-keys true)))))
         (dispatch (conj on-success @data))))
     (fn [error]
       (dispatch (conj on-failure error))))))
