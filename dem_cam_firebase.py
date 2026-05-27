import cv2
import threading
from ultralytics import solutions
import firebase_admin
from firebase_admin import credentials, db

# ==========================================
# 1. CẤU HÌNH GOOGLE FIREBASE DATABASE
# ==========================================
cred = credentials.Certificate("aiotclassroom.json")

firebase_admin.initialize_app(cred, {
    'databaseURL': 'https://aiotclassroom-default-rtdb.asia-southeast1.firebasedatabase.app'
})

ref = db.reference('smart_classroom/ai')
print("Kết nối Firebase thành công!")

so_nguoi_da_gui = -1     

# HÀM GỬI DỮ LIỆU CHẠY NGẦM
def gui_firebase_ngam(so_nguoi_gui):
    try:
        ref.update({'people_count': so_nguoi_gui})
        print(f"-> Cập nhật Firebase: {so_nguoi_gui} người")
    except Exception as e:
        print("Lỗi mạng khi gửi Firebase:", e)
        
# ==========================================
# 2. CÁC BIẾN GOM DỮ LIỆU ĐỂ TÌM SỐ ĐÔNG NHẤT
# ==========================================
danh_sach_ket_qua = []         
SO_LUONG_CAN_QUET = 30          

# ==========================================
# 3. CẤU HÌNH CAMERA VÀ AI YOLO
# ==========================================
cap = cv2.VideoCapture(0)
assert cap.isOpened(), "Lỗi: Không đọc được camera"

cap.set(cv2.CAP_PROP_FRAME_WIDTH, 640)
cap.set(cv2.CAP_PROP_FRAME_HEIGHT, 480)

w = int(cap.get(cv2.CAP_PROP_FRAME_WIDTH))
h = int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT))

region_points = {
    "Khu_vuc_dem": [(50, 50), (w-50, 50), (w-50, h-50), (50, h-50)]
}

# Khởi tạo đối tượng RegionCounter
regioncounter = solutions.RegionCounter(
    show=False,             
    region=region_points,   
    model="yolo26n.pt",     
    classes=[0],   
    verbose=False         
)

print("Hệ thống đang chạy... Nhấn 'q' để thoát.")

# ==========================================
# 4. VÒNG LẶP XỬ LÝ CHÍNH
# ==========================================
while cap.isOpened():
    success, im0 = cap.read()
    if not success:
        break

    if hasattr(regioncounter, 'region_counts'):
        regioncounter.region_counts = {"Khu_vuc_dem": 0}

    results = regioncounter(im0)

    # A. Lấy kết quả thô
    try:
        so_nguoi_tho = sum(regioncounter.region_counts.values()) if regioncounter.region_counts else 0
    except Exception:
        so_nguoi_tho = 0

    # B. THUẬT TOÁN GOM 30 LẦN VÀ TÌM SỐ XUẤT HIỆN NHIỀU NHẤT
    
    danh_sach_ket_qua.append(so_nguoi_tho)

    if len(danh_sach_ket_qua) == SO_LUONG_CAN_QUET:
        bang_dem = {}
        for so in danh_sach_ket_qua:
            if so in bang_dem:
                bang_dem[so] += 1
            else:
                bang_dem[so] = 1
                
        so_chot_cuoi_cung = -1
        so_lan_max = -1
        
        for so, so_lan in bang_dem.items():
            if so_lan > so_lan_max:
                so_lan_max = so_lan
                so_chot_cuoi_cung = so

        # C. ĐỒNG BỘ LÊN FIREBASE
        if so_chot_cuoi_cung != so_nguoi_da_gui:
            threading.Thread(target=gui_firebase_ngam, args=(int(so_chot_cuoi_cung),)).start()
            so_nguoi_da_gui = so_chot_cuoi_cung

        danh_sach_ket_qua.clear()

    cv2.imshow("He Thong Giam Sat AIoT", results.plot_im)

    if cv2.waitKey(1) & 0xFF == ord('q'):
        break

cap.release()
cv2.destroyAllWindows()
