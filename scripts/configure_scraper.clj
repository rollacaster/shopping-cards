(ns configure-scraper
  (:require [babashka.fs :as fs]
            [clojure.edn :as edn]
            [clojure.string :as str]))

(defn configure! []
  (let [console (or (System/console)
                    (throw (ex-info "Run bb configure-scraper in a terminal" {})))
        path "resources/.creds.edn"
        existing (if (fs/exists? path) (edn/read-string (slurp path)) {})]
    (print "Production Firebase email: ")
    (flush)
    (let [email (.readLine console)]
      (print "Production Firebase password (hidden): ")
      (flush)
      (let [password (some-> (.readPassword console) String.)]
        (when (or (str/blank? email) (str/blank? password))
          (throw (ex-info "Email and password are both required" {})))
        (let [tmp (fs/create-temp-file {:dir "resources" :posix-file-permissions "rw-------"})]
          (try
            (spit (str tmp) (prn-str (assoc existing :firebase-email email :firebase-password password)))
            (fs/move tmp path {:replace-existing true :atomic-move true})
            (finally (fs/delete-if-exists tmp))))))))
